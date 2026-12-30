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
| Medium | Recompensar prioridades e controlar duração adicional enquanto existirem unidades não alocadas |
| Soft | Recompensar duração adicional conforme prioridade e preferir horários de início mais cedo |

As unidades são ordenadas por prioridade decrescente na inicialização do modelo, como apoio à heurística de alocação.

### Granularidade

A configuração atual utiliza intervalos de 15 minutos para gerar horários candidatos.

As durações também são incrementadas em 15 minutos, a partir da duração mínima de cada unidade.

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
  "pinned": true
}
```

O horário e a duração são preservados.

Conflitos entre unidades fixadas são identificados antes da criação do dataset e retornam HTTP 400.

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
        "pinned": false
      },
      {
        "id": "concept-002",
        "minDurationInMinutes": 30,
        "priority": 80,
        "prerequisiteIds": ["concept-001"],
        "pinned": false
      }
    ]
  }
}
```

### Campos principais

| Campo | Descrição |
|---|---|
| `contentVersion` | Versão dos dados de entrada |
| `granularityInMinutes` | Intervalo entre horários candidatos |
| `days` | Janelas de disponibilidade |
| `id` | Identificador da unidade |
| `minDurationInMinutes` | Duração mínima |
| `allocatedDurationInMinutes` | Duração informada para unidades fixadas |
| `priority` | Prioridade da unidade |
| `prerequisiteIds` | Unidades que precisam ser concluídas antes |
| `startDateTime` | Horário inicial, obrigatório para unidades fixadas |
| `pinned` | Indica se a unidade deve permanecer fixada |

Para unidades livres, a duração é definida pelo Solver. O limite máximo é determinado internamente a partir da disponibilidade.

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
- Validar ciclos de dependência.
- Criar testes automatizados de integração para os filtros e endpoints.
- Avaliar a adoção da granularidade funcional de 10 minutos.

## 12. Princípio arquitetural

**O WikiStudy define o que estudar, as prioridades e a disponibilidade. O Timefold Service organiza as unidades no calendário.**
