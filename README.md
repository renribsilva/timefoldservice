# WikiStudy Timefold Service

Serviço de alocação de estudos do WikiStudy, desenvolvido com Java 21, Quarkus e Timefold Solver. Recebe unidades, prioridades, pré-requisitos e disponibilidade; retorna horários, durações e revisões reservadas.

## 1. Responsabilidades

| WikiStudy | Timefold Service |
|---|---|
| Define conteúdos, prioridades e durações mínimas | Aloca unidades e organiza horários |
| Informa pré-requisitos e disponibilidade | Respeita dependências e disponibilidade |
| Controla progresso e aprendizagem | Não controla progresso nem conteúdo das revisões |

## 2. Tecnologias

| Tecnologia | Versão |
|---|---|
| Java | 21 |
| Quarkus | 3.40.1.2 |
| Timefold Solver Service | 2.9.0 |
| Maven, Jackson e Docker | Build, JSON e containerização |

## 3. Arquitetura

```text
WikiStudy -> POST /v1/schedules -> ApiKeyFilter -> PinnedOverlapRequestFilter
          -> ScheduleConvertor -> Timetable -> Timefold Solver
          -> ScheduleConvertor -> Resposta REST -> WikiStudy
```

| Componente | Responsabilidade |
|---|---|
| `ScheduleRequest` | DTO de entrada e saída |
| `ScheduleConvertor` | Validação e conversão dos dados |
| `Timetable` | Modelo de planejamento e revisões reservadas |
| `StudyUnit` | Unidade de estudo; a variável de planejamento é o horário de início |
| `CurriculumPosition` | Posição na hierarquia curricular |
| `TimeGrain` / `AvailabilityWindow` | Horários candidatos e disponibilidade |
| `ReviewSession` / `ReviewPlanner` | Revisões reservadas e seu planejamento |
| `ExtraTimeDistributor` | Distribuição do tempo adicional |
| `FreeTimeCalculator` / `FreeInterval` | Tempo que sobrou após as alocações |
| `TimetableConstraintProvider` | Restrições e objetivos do Solver |
| `ApiKeyFilter` | Autenticação por API Key |
| `PinnedOverlapRequestFilter` | Rejeição antecipada de conflitos entre unidades fixadas |

## 4. Regras de planejamento

### Restrições e score

- Cada unidade deve caber integralmente em uma janela de disponibilidade.
- Unidades não podem se sobrepor.
- Pré-requisitos devem estar alocados e terminar antes da unidade dependente.
- A duração deve respeitar o mínimo.
- Unidades fixadas preservam horário e duração e devem respeitar disponibilidade e ausência de conflitos.

O Solver utiliza `HardMediumSoftScore`:

| Nível | Objetivo |
|---|---|
| `Hard` | Cumprir as restrições obrigatórias |
| `Medium` | Maximizar a soma das prioridades alocadas e favorecer a sequência curricular |
| `Soft` | Favorecer horários de início mais cedo |

As unidades são ordenadas por prioridade decrescente na inicialização do modelo.

### Duração adicional

O Solver aloca unidades livres com a duração mínima. Depois, `ExtraTimeDistributor` distribui o tempo restante em blocos de 15 minutos, conforme a prioridade e com retorno decrescente. Cada unidade pode chegar ao dobro do mínimo. Unidades fixadas funcionam como barreiras. O tempo adicional não altera o dia nem a ordem das unidades e não participa do score.

### Revisão espaçada

A configuração `review` é opcional:

```json
"review": { "everyDays": 1, "minDurationInMinutes": 30 }
```

`everyDays` define o intervalo em dias corridos, contado a partir do primeiro dia informado (`1`: diário; `2`: dias alternados). Cada revisão usa a duração configurada, com mínimo de 30 minutos, e é reservada antes do conteúdo novo. Por padrão, ocupa o primeiro horário livre do dia. `reviewStartDateTime` permite escolher outro horário dentro da janela. A resposta inclui `reviews`; quando não há horário, `reason` informa `SEM_DISPONIBILIDADE` ou `HORARIO_OCUPADO`.

### Tempo livre

A resposta traz `freeMinutes` (total) e `freeTime`, com os trechos da disponibilidade sem unidade nem revisão.

### Sequência curricular

A hierarquia é `Área → Módulo → Tema → Unidade temática → Tópico`. Cada unidade informa sua posição em `curriculumPosition`. O Solver favorece a ordem entre irmãos: temas no mesmo módulo, unidades temáticas no mesmo tema e tópicos na mesma unidade temática.

A sequência é uma preferência no score `Medium`, não uma restrição obrigatória. Compara os horários de início; a unidade anterior não precisa terminar antes da seguinte. Áreas e módulos podem avançar em paralelo. Dependências obrigatórias devem ser declaradas em `prerequisiteIds`. Em unidades sem tópico, `topicId` e `topicOrder` podem ser omitidos.

### Horários e unidades fixadas

`granularityInMinutes` define o intervalo entre horários candidatos de início. É configurável. As durações avançam em incrementos fixos de 15 minutos.

Para `pinned: true`, `startDateTime` é obrigatório e o horário é preservado. `allocatedDurationInMinutes` é opcional; quando omitido, utiliza `minDurationInMinutes`. Conflitos entre unidades fixadas são rejeitados antes da criação do dataset, com HTTP `400` e código `TIMEFOLD-20001`.

## 5. API

Autenticação: `Authorization: Bearer <TIMEFOLD_API_KEY>`.

Criação: `POST /v1/schedules` (`Content-Type: application/json`). Exemplo de requisição:

```json
{
  "config": {},
  "modelInput": {
    "contentVersion": "1.0.0",
    "timeConfiguration": {
      "granularityInMinutes": 15,
      "days": [{
        "startDateTime": "2027-01-04T19:00:00-03:00",
        "endDateTime": "2027-01-04T22:00:00-03:00"
      }]
    },
    "units": [{
      "id": "concept-001",
      "minDurationInMinutes": 45,
      "priority": 90,
      "prerequisiteIds": [],
      "pinned": false,
      "curriculumPosition": {
        "areaId": "LC", "areaOrder": 1,
        "moduleId": "lingua-portuguesa", "moduleOrder": 1,
        "themeId": "usos-da-lingua", "themeOrder": 1,
        "thematicUnitId": "usos-em-contexto", "thematicUnitOrder": 1,
        "topicId": "variacao-linguistica", "topicOrder": 1
      }
    }],
    "review": { "everyDays": 1, "minDurationInMinutes": 30 }
  }
}
```

`review` e `reviewStartDateTime` são opcionais. `reviewStartDateTime` pertence a cada item de `timeConfiguration.days`.

| Campo | Descrição |
|---|---|
| `contentVersion` | Versão dos dados |
| `granularityInMinutes` | Intervalo entre horários candidatos |
| `days` | Janelas de disponibilidade |
| `review.everyDays` | Intervalo entre revisões |
| `review.minDurationInMinutes` | Duração da revisão; mínimo de 30 minutos |
| `reviewStartDateTime` | Horário escolhido para a revisão no dia |
| `id`, `priority` | Identificador e prioridade da unidade |
| `minDurationInMinutes` | Duração mínima |
| `allocatedDurationInMinutes` | Duração informada para unidade fixada; opcional |
| `prerequisiteIds` | IDs das unidades que devem terminar antes desta |
| `startDateTime`, `pinned` | Horário e indicador de unidade fixada |
| `curriculumPosition` | Posição curricular da unidade |

`curriculumPosition` contém `areaId`, `areaOrder`, `moduleId`, `moduleOrder`, `themeId`, `themeOrder`, `thematicUnitId` e `thematicUnitOrder`. `topicId` e `topicOrder` podem ser omitidos em unidades sem tópico. IDs informados não podem ser vazios e ordens devem ser maiores que zero.

Uma requisição aceita retorna HTTP `202 Accepted` e um identificador:

```json
{ "id": "5f7fe389-ea11-48b3-9eee-61887aed99b0", "solverStatus": "DATASET_CREATED" }
```

Consulte com `GET /v1/schedules/{id}`. A resposta inclui estado, score, unidades alocadas, revisões e tempo livre.

| Estado | Significado |
|---|---|
| `DATASET_CREATED` | Dataset criado |
| `DATASET_VALIDATED` | Validação registrada |
| `SOLVING_ACTIVE` | Solver em execução |
| `SOLVING_COMPLETED` | Otimização concluída |
| `SOLVING_FAILED` | Falha no processamento |

`validationResult` pode retornar `VALIDATION_NOT_SUPPORTED`; a validação detalhada da plataforma não está implementada.

Conflitos entre unidades fixadas retornam HTTP `400` com código `TIMEFOLD-20001`.

## 6. Execução local

Requisitos: Java 21, Maven, Git, Python 3 (integração) e API Key do Timefold.

Crie `.env` na raiz:

```env
TIMEFOLD_API_KEY=sua_chave
```

Não versione esse arquivo. Inicie a aplicação:

```bash
set -a && source .env && set +a
mvn quarkus:dev -Dquarkus.http.port=8081 -Dquarkus.test.continuous-testing=disabled
```

Aplicação: `http://localhost:8081`.

```bash
mvn clean compile
mvn clean test
curl http://localhost:8081/q/health
```

## 7. Testes

### Automatizados

- `TimetableConstraintProviderTest`: horários, disponibilidade, pré-requisitos, prioridades e sequência curricular.
- `PinnedOverlapRequestFilterTest`: conflitos entre unidades fixadas e filtros.
- `ExtraTimeDistributorTest`: distribuição de tempo adicional.
- `ReviewPlannerTest`: planejamento de revisões.
- `FreeTimeCalculatorTest`: cálculo do tempo livre.
- `ScheduleConvertorTest`: conversão do modelo e duração na saída.

Execute com `mvn clean test`.

### Integração

Os oito payloads cobrem:

| Payload | Cenário | Resultado esperado |
|---|---|---|
| `test-payload-1.json` | Alocação em várias janelas | Todas as unidades alocadas |
| `test-payload-2.json` | Disponibilidade limitada | Alocação conforme prioridades e dependências |
| `test-payload-3.json` | Unidades fixadas | Horários e durações preservados |
| `test-payload-4.json` | Janelas menores que a duração mínima | Unidades inviáveis e dependentes não alocadas |
| `test-payload-5.json` | Conflito entre unidades fixadas | HTTP `400` / `TIMEFOLD-20001` |
| `test-payload-6.json` | Revisão diária | Revisão em cada dia elegível |
| `test-payload-7.json` | Revisão em dias alternados | Horário escolhido e dia curto sem revisão |
| `test-payload-8.json` | Revisão em conflito com unidade fixada | `HORARIO_OCUPADO` no primeiro dia |

Com a aplicação em execução e `.env` carregado, execute:

```bash
set -a && source .env && set +a
python3 scripts/test-timefold-integration.py
```

O script envia os oito payloads, acompanha os sete planejamentos aceitos e valida alocações, durações, disponibilidade, sobreposições, pré-requisitos, sequência curricular, unidades fixadas, revisões e tempo livre.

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

Ajuste limites de execução e dados de contato conforme o ambiente.

## 9. Docker

```bash
docker compose up -d --build
```

O serviço utiliza a porta `8080`, o arquivo `.env` e a rede Docker externa `mediawiki_default`. A rede deve existir antes da inicialização.

## 10. Estrutura do projeto

```text
timefoldservice/
├── scripts/test-timefold-integration.py
├── test-payload-1.json ... test-payload-8.json
└── src/
    ├── main/java/com/acme/schooltimetabling/
    │   ├── allocation/ (ExtraTimeDistributor, FreeTimeCalculator, ReviewPlanner)
    │   ├── domain/ (AvailabilityWindow, CurriculumPosition, FreeInterval,
    │   │            ReviewSession, StudyUnit, TimeGrain, Timetable)
    │   ├── rest/ (PinnedOverlapRequestFilter, ScheduleConvertor,
    │   │         ScheduleRequest, TimetableResource)
    │   ├── security/ApiKeyFilter
    │   └── solver/TimetableConstraintProvider
    └── test/java/com/acme/schooltimetabling/
        ├── allocation/ (ExtraTimeDistributorTest, FreeTimeCalculatorTest, ReviewPlannerTest)
        ├── rest/ (PinnedOverlapRequestFilterTest, ScheduleConvertorTest)
        └── solver/TimetableConstraintProviderTest
```

## 11. Próximas evoluções

- Definir agregação e prioridade de pré-requisitos compartilhados.
- Balancear a carga entre os dias.

## 12. Princípio arquitetural

**O WikiStudy define conteúdos, prioridades e disponibilidade. O Timefold Service organiza as unidades no calendário e reserva os horários de revisão.**
