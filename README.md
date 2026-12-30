# WikiStudy Timefold Service

Serviço de otimização de cronogramas de estudo do **WikiStudy**, desenvolvido com Java 21, Quarkus e Timefold Solver.

Recebe unidades de estudo, prioridades, pré-requisitos e janelas de disponibilidade. Retorna uma distribuição otimizada de horários e durações.

## 1. Responsabilidades

| WikiStudy | Timefold Service |
|---|---|
| Define conteúdos e prioridades | Seleciona unidades para alocação |
| Define durações mínimas | Otimiza as durações |
| Informa pré-requisitos | Respeita as precedências |
| Informa disponibilidade | Distribui as sessões |
| Controla progresso e aprendizagem | Não controla aprendizagem |
| Prepara sessões de revisão | Revisões ainda não implementadas |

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
ScheduleConvertor
    |
    v
Timetable
    |
    v
Timefold Solver
    |
    v
ScheduleConvertor
    |
    v
Resposta REST
    |
    v
WikiStudy
```

### Componentes

| Componente | Responsabilidade |
|---|---|
| `ScheduleRequest` | DTO de entrada e saída |
| `ScheduleConvertor` | Validação e conversão dos dados |
| `Timetable` | Modelo de planejamento |
| `StudyUnit` | Unidade de estudo e variável de planejamento |
| `CurriculumPosition` | Representação da posição da unidade na hierarquia curricular |
| `StudyPlacement` | Horário e duração alocados |
| `TimeGrain` | Possibilidade de início |
| `AvailabilityWindow` | Janela de disponibilidade |
| `TimetableConstraintProvider` | Restrições e objetivos de otimização |
| `ApiKeyFilter` | Autenticação por API Key |
| `PinnedOverlapRequestFilter` | Rejeição antecipada de conflitos entre unidades fixadas |

## 4. Regras de planejamento

### Restrições obrigatórias

- Cada unidade deve caber integralmente em uma janela de disponibilidade.
- Não são permitidas sobreposições entre unidades.
- Pré-requisitos precisam estar alocados e terminar antes das unidades dependentes.
- A duração não pode ser inferior ao mínimo.
- As durações respeitam incrementos de 15 minutos.
- Unidades fixadas preservam seus horários e durações.
- Unidades fixadas precisam respeitar a disponibilidade.
- Unidades fixadas não podem apresentar conflitos de horário.

### Otimização

O Solver utiliza `HardMediumSoftScore`:

| Nível | Objetivo |
|---|---|
| Hard | Respeitar as restrições obrigatórias |
| Medium | Recompensar prioridades, controlar duração adicional enquanto existirem unidades não alocadas e favorecer a sequência curricular |
| Soft | Recompensar duração adicional conforme prioridade e preferir horários de início mais cedo |

As unidades são ordenadas por prioridade decrescente na inicialização do modelo, como apoio à heurística de alocação.

### Sequência curricular

O WikiStudy organiza os conteúdos na seguinte hierarquia:

```text
Área
 └── Módulo
      └── Tema
           └── Unidade temática
                └── Tópico
```

Cada unidade de estudo informa sua posição curricular por meio de `curriculumPosition`.

O Solver favorece a ordem curricular em três níveis:

- Temas dentro do mesmo módulo.
- Unidades temáticas dentro do mesmo tema.
- Tópicos dentro da mesma unidade temática.

Essa sequência é preferencial, não obrigatória. Uma inversão gera penalidade no score `Medium`, mas não impede a alocação.

A preferência considera a ordem dos horários de início. Uma inversão ocorre quando uma unidade curricular posterior começa antes de uma unidade anterior. A regra não exige que a unidade anterior termine antes da seguinte.

Áreas e módulos podem avançar em paralelo. A ordem registrada para esses níveis é informativa e não cria precedência entre eles.

Dependências que exigem a conclusão de uma unidade antes do início de outra devem ser expressas por `prerequisiteIds`.

### Granularidade

O campo `granularityInMinutes` define o intervalo entre os horários candidatos. No exemplo de configuração, utiliza-se uma granularidade de 15 minutos.

As durações também são incrementadas em 15 minutos, a partir da duração mínima de cada unidade. Esse incremento é independente da granularidade utilizada para gerar os horários candidatos.

### Unidades fixadas

Uma unidade pode ser marcada como `pinned`.

```json
{
  "id": "concept-001",
  "minDurationInMinutes": 45,
  "allocatedDurationInMinutes": 45,
  "priority": 90,
  "prerequisiteIds": [],
  "startDateTime": "2027-01-04T19:00:00-03:00",
  "pinned": true,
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
```

O horário e a duração são preservados.

Conflitos entre unidades fixadas são identificados antes da criação do dataset e retornam HTTP `400`.

## 5. API

### Autenticação

As requisições utilizam:

```http
Authorization: Bearer <TIMEFOLD_API_KEY>
```

### Criar planejamento

```http
POST /v1/schedules
Content-Type: application/json
```

### Payload

```json
{
  "config": {},
  "modelInput": {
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
      },
      {
        "id": "concept-002",
        "minDurationInMinutes": 30,
        "priority": 80,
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
          "topicId": "generos-textuais",
          "topicOrder": 2
        }
      }
    ]
  }
}
```

Nesse exemplo, as duas unidades pertencem à mesma unidade temática. `concept-001` possui `topicOrder` 1, enquanto `concept-002` possui `topicOrder` 2. Como não existe dependência explícita entre elas, o exemplo demonstra a preferência pela sequência curricular independentemente de `prerequisiteIds`.

### Campos principais

| Campo | Descrição |
|---|---|
| `contentVersion` | Versão dos dados de entrada |
| `granularityInMinutes` | Intervalo entre horários candidatos |
| `days` | Janelas de disponibilidade |
| `id` | Identificador único da unidade de estudo |
| `minDurationInMinutes` | Duração mínima da unidade, em minutos |
| `allocatedDurationInMinutes` | Duração informada para unidades fixadas |
| `priority` | Prioridade da unidade |
| `prerequisiteIds` | Identificadores dos conceitos que precisam ser concluídos antes da unidade |
| `startDateTime` | Horário inicial, obrigatório para unidades fixadas |
| `pinned` | Indica se a unidade deve permanecer fixada |
| `curriculumPosition` | Posição curricular obrigatória da unidade |

### Posição curricular

Toda unidade de estudo deve informar sua posição na estrutura curricular:

```text
Área
 └── Módulo
      └── Tema
           └── Unidade temática
                └── Tópico
```

O objeto `curriculumPosition` possui os seguintes campos:

| Campo | Tipo | Descrição |
|---|---|---|
| `areaId` | String | Identificador da área |
| `areaOrder` | Integer | Ordem informativa da área |
| `moduleId` | String | Identificador do módulo |
| `moduleOrder` | Integer | Ordem informativa do módulo dentro da área |
| `themeId` | String | Identificador do tema |
| `themeOrder` | Integer | Ordem do tema dentro do módulo |
| `thematicUnitId` | String | Identificador da unidade temática |
| `thematicUnitOrder` | Integer | Ordem da unidade temática dentro do tema |
| `topicId` | String | Identificador do tópico |
| `topicOrder` | Integer | Ordem do tópico dentro da unidade temática |

Todos os identificadores são obrigatórios e todas as ordens devem ser maiores que zero.

### Sequência curricular

O Solver utiliza a posição curricular para favorecer a progressão dos estudos:

- Temas seguem preferencialmente sua ordem dentro do mesmo módulo.
- Unidades temáticas seguem preferencialmente sua ordem dentro do mesmo tema.
- Tópicos seguem preferencialmente sua ordem dentro da mesma unidade temática.

Essa sequência é preferencial, não obrigatória. Inversões geram penalidades no nível `Medium` do score, mas não impedem a alocação.

A preferência considera os horários de início das unidades. Portanto, a unidade anterior não precisa terminar antes do início da seguinte para que a sequência seja considerada respeitada.

Áreas e módulos podem avançar em paralelo. A ordem desses níveis é informativa e não estabelece precedência entre eles.

A sequência curricular também não substitui `prerequisiteIds`. Os pré-requisitos representam dependências conceituais explícitas e continuam sendo restrições obrigatórias do planejamento.

### Duração das unidades

Para unidades livres, a duração é definida pelo Solver, respeitando a duração mínima e os incrementos de 15 minutos.

O limite máximo é determinado internamente a partir das janelas de disponibilidade.

Para unidades fixadas (`pinned: true`), o horário e a duração informados são preservados. Quando `allocatedDurationInMinutes` não é informado, utiliza-se a duração mínima.

### Resposta

Uma requisição aceita retorna HTTP `202 Accepted` e um identificador:

```json
{
  "id": "5f7fe389-ea11-48b3-9eee-61887aed99b0",
  "solverStatus": "DATASET_CREATED"
}
```

### Consultar planejamento

```http
GET /v1/schedules/{id}
```

A consulta retorna o estado da execução, o score e as unidades alocadas.

### Estados

| Estado | Significado |
|---|---|
| `DATASET_CREATED` | Dataset criado |
| `DATASET_VALIDATED` | Etapa de validação registrada |
| `SOLVING_ACTIVE` | Solver em execução |
| `SOLVING_COMPLETED` | Otimização concluída |
| `SOLVING_FAILED` | Falha durante o processamento |

O campo `validationResult` pode retornar `VALIDATION_NOT_SUPPORTED`, pois a validação detalhada da plataforma não está implementada.

### Erros

Conflitos entre unidades fixadas retornam:

```http
HTTP/1.1 400 Bad Request
```

Exemplo:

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

### Configurar ambiente

Criar `.env` na raiz:

```env
TIMEFOLD_API_KEY=sua_chave
```

Não versionar esse arquivo.

### Iniciar aplicação

```bash
set -a && source .env && set +a

mvn quarkus:dev \
  -Dquarkus.http.port=8081 \
  -Dquarkus.test.continuous-testing=disabled
```

Aplicação:

```text
http://localhost:8081
```

### Comandos

```bash
# Compilação
mvn clean compile

# Testes
mvn clean test

# Saúde
curl http://localhost:8081/q/health
```

## 7. Testes

### Automatizados

Os testes de `TimetableConstraintProviderTest` verificam:

- Sobreposição.
- Disponibilidade.
- Pré-requisitos.
- Prioridades.
- Duração mínima e adicional.
- Alocação de unidades.
- Restrições de horários.
- Preferência pela ordem dos temas dentro do mesmo módulo.
- Preferência pela ordem das unidades temáticas dentro do mesmo tema.
- Preferência pela ordem dos tópicos dentro da mesma unidade temática.
- Ausência de penalidade de sequência entre módulos diferentes.

Executar:

```bash
mvn clean test
```

### Cenários de integração

Os arquivos JSON na raiz do projeto representam cinco cenários:

| Arquivo | Cenário | Resultado esperado |
|---|---|---|
| `test-payload-1.json` | Alocação completa em múltiplas janelas | Todas as unidades alocadas |
| `test-payload-2.json` | Disponibilidade limitada | Priorização das unidades |
| `test-payload-3.json` | Unidades fixadas | Preservação dos horários |
| `test-payload-4.json` | Pré-requisitos impossíveis | Dependentes não alocadas |
| `test-payload-5.json` | Conflito entre unidades fixadas | HTTP 400 |

Todas as unidades desses arquivos devem conter `curriculumPosition`, pois esse campo é obrigatório na entrada da API.

Exemplo:

```bash
curl -i -X POST http://localhost:8081/v1/schedules \
  -H "Authorization: Bearer $TIMEFOLD_API_KEY" \
  -H "Content-Type: application/json" \
  --data-binary @test-payload-1.json
```

Os cinco cenários foram executados manualmente e apresentaram os resultados esperados.

## 8. Configuração

Arquivo:

```text
src/main/resources/application.properties
```

Configuração atual:

```properties
ai.timefold.storage.path=target
ai.timefold.storage.ttl=P1D

ai.timefold.model.default-config.termination.spent-limit=PT30M
ai.timefold.model.default-config.termination.unimproved-spent-limit=PT5M
ai.timefold.platform.termination.spent-limit=PT30S

quarkus.log.min-level=INFO
quarkus.log.level=INFO

timefold.model.api-version=v1
timefold.application.name=my-model

timefold.application.contact.email=example@acme.com
timefold.application.contact.name=A.C.M.E.
timefold.application.contact.url=https://acme.com

timefold.api-key=${TIMEFOLD_API_KEY}
```

Os limites de execução devem ser ajustados conforme a complexidade dos planejamentos.

Os dados de nome e contato ainda são valores de exemplo.

## 9. Docker

O serviço utiliza Docker Compose.

```bash
docker compose up -d --build
```

A configuração atual:

- Executa o serviço na porta 8080.
- Utiliza o arquivo `.env`.
- Conecta-se à rede Docker externa `mediawiki_default`.

Essa rede precisa existir antes da inicialização.

## 10. Estrutura do projeto

```text
timefoldservice/
├── .env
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
└── src/
    ├── main/
    │   ├── java/
    │   │   └── com/acme/schooltimetabling/
    │   │       ├── config/
    │   │       │   └── jackson/
    │   │       ├── domain/
    │   │       │   ├── AvailabilityWindow.java
    │   │       │   ├── CurriculumPosition.java
    │   │       │   ├── StudyPlacement.java
    │   │       │   ├── StudyUnit.java
    │   │       │   ├── TimeGrain.java
    │   │       │   └── Timetable.java
    │   │       ├── rest/
    │   │       │   ├── PinnedOverlapRequestFilter.java
    │   │       │   ├── ScheduleConvertor.java
    │   │       │   ├── ScheduleRequest.java
    │   │       │   └── TimetableResource.java
    │   │       ├── security/
    │   │       │   └── ApiKeyFilter.java
    │   │       └── solver/
    │   │           └── TimetableConstraintProvider.java
    │   └── resources/
    │       └── application.properties
    └── test/
        └── java/
            └── com/acme/schooltimetabling/
                └── solver/
                    └── TimetableConstraintProviderTest.java
```

## 11. Próximas evoluções

- Implementar sessões de revisão espaçada.
- Limitar a uma revisão por dia.
- Definir agregação e prioridade de pré-requisitos compartilhados.
- Implementar equilíbrio da carga entre dias.
- Criar testes automatizados de integração para os filtros e endpoints.

## 12. Princípio arquitetural

**O WikiStudy define o que estudar, as prioridades e a disponibilidade. O Timefold Service organiza as unidades no calendário.**
