# WikiStudy Timefold Service

Serviço de alocação e otimização de cronogramas de estudo do WikiStudy. Desenvolvido com Java 21, Quarkus e Timefold Solver.

Recebe unidades de estudo, prioridades, pré-requisitos e janelas de disponibilidade. Retorna horários e durações alocados.

## 1. Responsabilidades

| WikiStudy | Timefold Service |
|---|---|
| Define conteúdos, prioridades e durações mínimas | Seleciona unidades e otimiza as durações |
| Informa pré-requisitos e disponibilidade | Respeita dependências e distribui as unidades |
| Controla progresso e aprendizagem | Não controla progresso nem aprendizagem |

O serviço apenas reserva o horário das revisões; o conteúdo delas e o acompanhamento da aprendizagem ficam fora.

## 2. Tecnologias

| Tecnologia | Versão |
|---|---|
| Java | 21 |
| Quarkus | 3.40.1.2 |
| Timefold Solver Service | 2.9.0 |
| Maven | Build |
| Jackson | JSON |
| Docker | Containerização |

## 3. Arquitetura

```text
WikiStudy
   |
   v
POST /v1/schedules
   |
   v
ApiKeyFilter
   |
   v
PinnedOverlapRequestFilter
   |
   v
Timefold Service
   |
   v
ScheduleConvertor -> Timetable -> Timefold Solver
   |
   v
ScheduleConvertor -> Resposta REST
   |
   v
WikiStudy
```

| Componente | Responsabilidade |
|---|---|
| `ScheduleRequest` | DTO de entrada e saída |
| `ScheduleConvertor` | Validação e conversão dos dados |
| `Timetable` | Modelo de planejamento |
| `StudyUnit` | Unidade de estudo e variável de planejamento |
| `CurriculumPosition` | Posição na hierarquia curricular |
| `StudyPlacement` | Horário e duração alocados |
| `TimeGrain` | Horários candidatos de início |
| `AvailabilityWindow` | Janela de disponibilidade |
| `TimetableConstraintProvider` | Restrições e objetivos do Solver |
| `ApiKeyFilter` | Autenticação por API Key |
| `PinnedOverlapRequestFilter` | Rejeição antecipada de conflitos entre unidades fixadas |

## 4. Regras de planejamento

### Restrições obrigatórias

- Cada unidade deve caber em uma janela de disponibilidade.
- Unidades não podem se sobrepor.
- Pré-requisitos devem estar alocados e terminar antes da unidade dependente.
- A duração deve ser igual ou superior à duração mínima.
- O Solver posiciona as unidades com a duração mínima. Depois, o tempo que sobra em cada janela é distribuído em blocos de 15 minutos, conforme a prioridade e com retorno decrescente, até o dobro do mínimo. O extra não muda o dia nem a ordem das unidades, e o score não o considera.
- Unidades fixadas preservam horário e duração e devem respeitar disponibilidade e ausência de conflitos.

### Otimização

O Solver utiliza `HardMediumSoftScore`:

| Nível | Objetivo |
|---|---|
| `Hard` | Cumprir as restrições obrigatórias |
| `Medium` | Priorizar unidades e, abaixo disso, favorecer a sequência curricular |
| `Soft` | Favorecer o início mais cedo no calendário |

As unidades são ordenadas por prioridade decrescente na inicialização do modelo, como apoio à heurística de alocação.

### Revisão espaçada

`review` é opcional:

```json
"review": { "everyDays": 1, "minDurationInMinutes": 30 }
```

- `everyDays`: 1 é todo dia; 2 é dia sim, dia não, contado no calendário a partir do primeiro dia enviado.
- Cada revisão tem exatamente a duração informada (mínimo de 30) e é reservada antes do conteúdo novo.
- Por padrão ocupa o primeiro horário livre do dia. Para fixar outro, informe `reviewStartDateTime` na janela. Ele vale apenas em dias de revisão.
- A resposta traz `reviews`. Sem horário, `reason` é `SEM_DISPONIBILIDADE` ou `HORARIO_OCUPADO` (horário escolhido em conflito com unidade fixada).

### Sequência curricular

A hierarquia curricular é:

```text
Área
└── Módulo
    └── Tema
        └── Unidade temática
            └── Tópico
```

Cada unidade informa sua posição em `curriculumPosition`. O Solver favorece a ordem entre irmãos em três níveis:

- Temas do mesmo módulo.
- Unidades temáticas do mesmo tema.
- Tópicos da mesma unidade temática.

A sequência é uma preferência no score `Medium`, não uma restrição obrigatória. A comparação considera os horários de início: a unidade posterior não deve começar antes da anterior. Não é necessário que a anterior termine antes do início da seguinte.

Áreas e módulos podem avançar em paralelo. Suas ordens são informativas e não criam precedência. Dependências obrigatórias devem ser declaradas em `prerequisiteIds`.

### Horários e durações

`granularityInMinutes` define o intervalo entre os horários candidatos de início. Esse valor é configurável. As durações, por sua vez, avançam sempre em incrementos de 15 minutos a partir da duração mínima.

### Unidades fixadas

Uma unidade com `pinned: true` mantém o horário e a duração informados. `startDateTime` é necessário; `allocatedDurationInMinutes` é opcional e, quando omitido, assume o valor de `minDurationInMinutes`.

Conflitos entre unidades fixadas são rejeitados antes da criação do dataset, com HTTP `400` e código `TIMEFOLD-20001`.

## 5. API

### Autenticação

```http
Authorization: Bearer <TIMEFOLD_API_KEY>
```

### Criar planejamento

```http
POST /v1/schedules
Content-Type: application/json
```

Exemplo mínimo de `modelInput`:

```json
{
  "contentVersion": "1.0.0",
  "timeConfiguration": {
    "granularityInMinutes": 15,
    "days": [
      {
        "startDateTime": "2027-01-04T19:00:00-03:00",
        "endDateTime": "2027-01-04T22:00:00-03:00"
      }
    ]
  },
  "units": [
    {
      "id": "concept-001",
      "minDurationInMinutes": 45,
      "priority": 90,
      "prerequisiteIds": [],
      "pinned": false,
      "curriculumPosition": {
        "areaId": "LC",
        "areaOrder": 1,
        "moduleId": "lingua-portuguesa",
        "moduleOrder": 1,
        "themeId": "usos-da-lingua",
        "themeOrder": 1,
        "thematicUnitId": "usos-em-contexto",
        "thematicUnitOrder": 1,
        "topicId": "variacao-linguistica",
        "topicOrder": 1
      }
    }
  ]
}
```

### Campos de entrada

| Campo | Descrição |
|---|---|
| `contentVersion` | Versão dos dados de entrada |
| `granularityInMinutes` | Intervalo entre horários candidatos |
| `days` | Janelas de disponibilidade |
| `id` | Identificador único da unidade |
| `minDurationInMinutes` | Duração mínima, em minutos |
| `allocatedDurationInMinutes` | Duração da unidade fixada; opcional |
| `priority` | Prioridade da unidade |
| `prerequisiteIds` | IDs das unidades que devem terminar antes desta |
| `startDateTime` | Início da unidade fixada |
| `pinned` | Indica se horário e duração devem ser preservados |
| `curriculumPosition` | Posição curricular obrigatória |

`curriculumPosition` contém os campos `areaId`, `areaOrder`, `moduleId`, `moduleOrder`, `themeId`, `themeOrder`, `thematicUnitId`, `thematicUnitOrder`, `topicId` e `topicOrder`. `topicId` e `topicOrder` podem ser omitidos em unidades sem tópicos (pré-requisitos). Os demais IDs são obrigatórios e não vazios, e as demais ordens devem ser maiores que zero.

### Resposta e consulta

Uma requisição aceita retorna HTTP `202 Accepted`:

```json
{
  "id": "5f7fe389-ea11-48b3-9eee-61887aed99b0",
  "solverStatus": "DATASET_CREATED"
}
```

Consulte o planejamento por meio de:

```http
GET /v1/schedules/{id}
```

A consulta retorna o estado, o score e as unidades alocadas.

| Estado | Significado |
|---|---|
| `DATASET_CREATED` | Dataset criado |
| `DATASET_VALIDATED` | Etapa de validação registrada |
| `SOLVING_ACTIVE` | Solver em execução |
| `SOLVING_COMPLETED` | Otimização concluída |
| `SOLVING_FAILED` | Falha no processamento |

`validationResult` pode retornar `VALIDATION_NOT_SUPPORTED`; a validação detalhada da plataforma não está implementada.

### Erros

Conflitos entre unidades fixadas retornam HTTP `400`:

```json
{
  "code": "TIMEFOLD-20001",
  "message": "As unidades fixadas possuem horários sobrepostos: concept-001 e concept-002."
}
```

## 6. Execução local

### Requisitos

- Java 21
- Maven
- Git
- API Key do Timefold

Crie um arquivo `.env` na raiz do projeto:

```env
TIMEFOLD_API_KEY=sua_chave
```

Não versione esse arquivo.

Inicie a aplicação:

```bash
set -a && source .env && set +a
mvn quarkus:dev \
  -Dquarkus.http.port=8081 \
  -Dquarkus.test.continuous-testing=disabled
```

Aplicação: `http://localhost:8081`.

Comandos úteis:

```bash
mvn clean compile
mvn clean test
curl http://localhost:8081/q/health
```

## 7. Testes

### Testes automatizados

`TimetableConstraintProviderTest` cobre restrições de horário, disponibilidade, pré-requisitos, prioridades, durações e sequência curricular.

`PinnedOverlapRequestFilterTest` cobre conflitos entre unidades fixadas, horários adjacentes, equivalência de fusos, duração padrão e ordem dos filtros.

Execute todos os testes com:

```bash
mvn clean test
```

Última execução registrada: **33 testes aprovados, sem falhas ou erros**, com Java 21.

### Testes de integração

Os cinco payloads `test-payload-1.json` a `test-payload-5.json` cobrem:

| Payload | Cenário | Resultado esperado |
|---|---|---|
| `test-payload-1.json` | Alocação em várias janelas | Todas as unidades alocadas |
| `test-payload-2.json` | Disponibilidade limitada | Alocação conforme prioridade e dependências |
| `test-payload-3.json` | Unidades fixadas | Horários e durações preservados |
| `test-payload-4.json` | Janelas menores que a duração mínima | Unidades inviáveis e dependentes não alocadas |
| `test-payload-5.json` | Conflito entre unidades fixadas | HTTP `400` / `TIMEFOLD-20001` |
| `test-payload-6.json` | Revisão diária | Três revisões no começo de cada dia |
| `test-payload-7.json` | Revisão em dias alternados | Horário escolhido respeitado e dia curto sem revisão |
| `test-payload-8.json` | Revisão em conflito com unidade fixada | `HORARIO_OCUPADO` no primeiro dia |

Execute o script com a aplicação em funcionamento e as variáveis de ambiente carregadas:

```bash
set -a && source .env && set +a
python3 scripts/test-timefold-integration.py
```

O script envia os cinco payloads, acompanha a conclusão dos quatro planejamentos aceitos e valida alocações, durações, disponibilidade, sobreposições, pré-requisitos, sequência curricular e unidades fixadas.

Última execução registrada: **os cinco cenários passaram**.

## 8. Configuração

Arquivo: `src/main/resources/application.properties`.

```properties
ai.timefold.storage.path=target
ai.timefold.storage.ttl=P1D

timefold.model.default-config.termination.spent-limit=PT30M
timefold.model.default-config.termination.unimproved-spent-limit=PT5M
timefold.model.termination.spent-limit=PT30S

quarkus.log.min-level=INFO
quarkus.log.level=INFO

timefold.model.api-version=v1
timefold.model.name=my-model

timefold.model.contact.email=example@acme.com
timefold.model.contact.name=A.C.M.E.
timefold.model.contact.url=https://acme.com

timefold.api-key=${TIMEFOLD_API_KEY}
```

Ajuste os limites de execução e os dados de contato conforme o ambiente.

## 9. Docker

Inicie o serviço com:

```bash
docker compose up -d --build
```

A configuração utiliza a porta `8080`, o arquivo `.env` e a rede Docker externa `mediawiki_default`. Essa rede deve existir antes da inicialização.

## 10. Estrutura do projeto

```text
timefoldservice/
├── .gitignore
├── pom.xml
├── Dockerfile
├── compose.yaml
├── README.md
├── test-payload-1.json
├── test-payload-2.json
├── test-payload-3.json
├── test-payload-4.json
├── test-payload-5.json
├── scripts/
│   └── test-timefold-integration.py
└── src/
    ├── main/
    │   ├── java/com/acme/schooltimetabling/
    │   │   ├── config/jackson/
    │   │   ├── domain/
    │   │   │   ├── AvailabilityWindow.java
    │   │   │   ├── CurriculumPosition.java
    │   │   │   ├── StudyPlacement.java
    │   │   │   ├── StudyUnit.java
    │   │   │   ├── TimeGrain.java
    │   │   │   └── Timetable.java
    │   │   ├── rest/
    │   │   │   ├── PinnedOverlapRequestFilter.java
    │   │   │   ├── ScheduleConvertor.java
    │   │   │   ├── ScheduleRequest.java
    │   │   │   └── TimetableResource.java
    │   │   ├── security/ApiKeyFilter.java
    │   │   └── solver/TimetableConstraintProvider.java
    │   └── resources/application.properties
    └── test/java/com/acme/schooltimetabling/
        ├── rest/PinnedOverlapRequestFilterTest.java
        └── solver/TimetableConstraintProviderTest.java
```

## 11. Próximas evoluções

- Definir agregação e prioridade de pré-requisitos compartilhados.
- Balancear a carga entre os dias.

## 12. Princípio arquitetural

**O WikiStudy define o que estudar, as prioridades e a disponibilidade. O Timefold Service organiza as unidades no calendário.**
