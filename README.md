# WikiStudy Timefold Service

Serviço de otimização de cronogramas de estudo do **WikiStudy**, desenvolvido com Java, Quarkus e Timefold Solver.

Recebe unidades programáveis, prioridades, disponibilidades e sessões de revisão preparadas pelo WikiStudy. Retorna uma distribuição otimizada de horários.

## 1. Responsabilidades

| WikiStudy | Timefold |
|---|---|
| Identifica unidades programáveis | Seleciona unidades para o planejamento |
| Calcula prioridades pedagógicas | Utiliza as prioridades recebidas |
| Define tempos mínimos | Distribui o tempo disponível |
| Informa pré-requisitos | Respeita precedências |
| Informa disponibilidade | Posiciona sessões |
| Registra conclusões e interrupções | Não controla aprendizagem |
| Prepara sessões de revisão | Posiciona revisões |

O estudante informa sua disponibilidade, define prioridades pessoais dos módulos e escolhe os conteúdos e a duração das revisões.

## 2. Tecnologias

| Tecnologia | Versão / utilização |
|---|---|
| Java | 21 |
| Quarkus | 3.40.1.2 |
| Timefold Solver CE | 2.9.0 |
| Maven | Build |
| REST API | Integração |
| Jackson | JSON |
| Docker | Containerização |
| Caddy | Proxy reverso |
| Tailscale Funnel | Exposição externa |

## 3. Arquitetura

```text
WikiStudy
    |
    v
ScheduleRequest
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
Timetable otimizado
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

### Componentes principais

| Componente | Responsabilidade |
|---|---|
| `ScheduleRequest` | DTO de entrada e saída |
| `ScheduleConvertor` | Conversão entre DTO e modelo do Solver |
| `Timetable` | Modelo de planejamento |
| `StudyUnit` | Unidade programável |
| `TimeGrain` | Instante possível para início de sessão |
| `AvailabilityWindow` | Intervalo disponível |
| `TimetableConstraintProvider` | Restrições e preferências do Solver |

O `ScheduleConvertor` também preserva os dados originais ao incorporar os horários calculados à resposta.

## 4. Regras de planejamento

| Regra | Definição |
|---|---|
| Disponibilidade | Respeitar os intervalos informados |
| Sobreposição | Impedir conflitos entre sessões |
| Pré-requisitos | A sessão anterior deve terminar antes da dependente |
| Prioridade | Se nem tudo couber, deixar de fora a menor soma de prioridades |
| Tempo mínimo | Nunca reduzir o valor informado pelo WikiStudy |
| Tempo adicional | Permitir alocação superior ao mínimo |
| Sessões | Uma por unidade programável |
| Horário fixado | Preservar sessões fixadas |
| Granularidade atual | 15 minutos |
| Intervalos | Utilizar intervalos semiabertos `[início, término)` |
| Equilíbrio | Distribuir a carga entre os dias |

A prioridade pedagógica é calculada pelo WikiStudy. O Timefold recebe esse valor e o utiliza na otimização.

**Granularidade:** a configuração atual do Timefold utiliza intervalos de 15 minutos. A granularidade funcional de 10 minutos definida anteriormente para o WikiStudy ainda não está implementada no serviço. Para adotá-la, será necessário alterar e validar a configuração e o modelo de horários.

### Pré-requisitos compartilhados

- Um pré-requisito compartilhado deve ser programado uma única vez, mesmo quando várias unidades dependem dele.
- Sua duração é de 15 minutos.
- A conclusão e a elegibilidade dos dependentes são controladas pelo WikiStudy.
- O Timefold respeita a precedência informada.

A regra de agregação de prioridade para pré-requisitos compartilhados ainda precisa ser formalizada.

### Horários fixados

Uma unidade pode receber:

```json
{
  "pinned": true,
  "startDateTime": "2027-01-04T19:00:00-03:00"
}
```

O Solver deve preservar esse horário. Uma unidade fixada precisa possuir `startDateTime`.

### Revisões espaçadas

- O estudante escolhe livremente os conteúdos.
- O estudante define a duração, com mínimo de 30 minutos.
- É permitida no máximo uma sessão de revisão por dia.
- O WikiStudy prepara e envia a sessão.
- O Timefold apenas posiciona a sessão.

A duração e os conteúdos da revisão não podem ser alterados pelo Solver.

## 5. API

### Criar planejamento

```http
POST /v1/schedules
```

Autenticação:

```http
Authorization: Bearer <TIMEFOLD_API_KEY>
```

### Payload

Exemplo baseado no contrato técnico atual:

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
        "durationInMinutes": 45,
        "priority": 90,
        "prerequisiteIds": [],
        "pinned": false
      },
      {
        "id": "concept-002",
        "durationInMinutes": 30,
        "priority": 80,
        "prerequisiteIds": ["concept-001"],
        "pinned": false
      }
    ]
  }
}
```

**Limitação do contrato atual:** `durationInMinutes` não distingue tempo mínimo de tempo efetivamente alocado. Essa evolução ainda está pendente.

O exemplo representa a granularidade atual de 15 minutos, não a granularidade funcional de 10 minutos anteriormente definida.

### Resposta

A criação retorna `202 Accepted` e um identificador para consulta.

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

A resposta disponibiliza o estado da execução, o score e o resultado do planejamento.

Estados observados:

| Estado | Significado |
|---|---|
| `DATASET_CREATED` | Planejamento criado |
| `SOLVING_ACTIVE` | Otimização em andamento |
| `SOLVING_COMPLETED` | Otimização concluída |

O WikiStudy deve consultar o resultado até a conclusão do processamento.

## 6. Configuração local

### Requisitos

- Java 21
- Maven
- Git
- Chave de API do Timefold

### Variáveis de ambiente

Criar `.env` na raiz:

```env
TIMEFOLD_API_KEY=sua_chave_aqui
```

Não versionar esse arquivo.

### Executar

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

### Outros comandos

```bash
# Saúde
curl http://localhost:8081/q/health

# Compilação
mvn clean compile

# Testes
mvn test
```

### Teste de integração

Enviar o arquivo `test-payload.json`:

```bash
set -a && source .env && set +a

curl -i -X POST http://localhost:8081/v1/schedules \
  -H "Authorization: Bearer $TIMEFOLD_API_KEY" \
  -H "Content-Type: application/json" \
  --data-binary @test-payload.json
```

## 7. Configurações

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

Os limites de execução devem ser ajustados conforme a complexidade dos planejamentos. Os dados de contato e o nome da aplicação devem ser substituídos pelos valores definitivos do projeto.

## 8. Estrutura do projeto

```text
timefoldservice/
├── .env
├── .gitignore
├── pom.xml
├── Dockerfile
├── README.md
├── test-payload.json
└── src/
    ├── main/
    │   ├── java/
    │   │   └── com/acme/schooltimetabling/
    │   │       ├── domain/
    │   │       │   ├── Timetable.java
    │   │       │   ├── StudyUnit.java
    │   │       │   ├── TimeGrain.java
    │   │       │   └── AvailabilityWindow.java
    │   │       └── rest/
    │   │           ├── TimetableResource.java
    │   │           ├── ScheduleRequest.java
    │   │           └── ScheduleConvertor.java
    │   └── resources/
    │       └── application.properties
    └── test/
        └── java/
```

## 9. Segurança

- Não versionar `.env`.
- Não expor a API Key em logs ou no frontend.
- Realizar chamadas pelo backend do WikiStudy.
- Utilizar HTTPS em ambientes externos.
- Proteger os endpoints com autenticação.

## 10. Estado do desenvolvimento

### Funcionando e testado

- [x] Compilação do projeto.
- [x] Inicialização da API REST.
- [x] Autenticação por API Key.
- [x] Criação de planejamentos.
- [x] Consulta de planejamentos.
- [x] Conversão entre DTO e modelo interno.
- [x] Execução do Solver.
- [x] Retorno de horários calculados.
- [x] Finalização da execução.

### Pendente de validação ou implementação

- [ ] Validar todas as constraints.
- [ ] Testar ausência de sobreposição.
- [ ] Testar disponibilidade em múltiplos dias.
- [ ] Validar precedência dos pré-requisitos.
- [ ] Validar horários fixados.
- [ ] Validar priorização pedagógica.
- [ ] Implementar seleção com disponibilidade insuficiente.
- [ ] Separar tempo mínimo e tempo alocado.
- [ ] Implementar distribuição de tempo adicional.
- [ ] Alterar a granularidade de 15 para 10 minutos, caso o requisito funcional seja mantido.
- [ ] Implementar sessões de revisão.
- [ ] Garantir uma revisão por dia.
- [ ] Implementar equilíbrio da carga diária.
- [ ] Criar testes automatizados das regras.

### Resultado do primeiro teste

```text
solverStatus: SOLVING_COMPLETED
score: 0hard/0medium/0soft
validation: VALIDATION_NOT_SUPPORTED
```

A execução foi concluída e retornou horários, mas esses resultados não comprovam que as regras de negócio estejam implementadas corretamente.

A validação das constraints e do score continua pendente.

## 11. Direção de implementação

1. Adequar o contrato da API às regras do WikiStudy.
2. Implementar e testar as restrições obrigatórias.
3. Implementar seleção e alocação de tempo.
4. Incorporar pré-requisitos compartilhados.
5. Implementar revisões espaçadas.
6. Implementar equilíbrio e diversidade.
7. Validar cada funcionalidade com testes.

A infraestrutura Quarkus e o Solver existentes devem ser preservados, adaptando os modelos gradualmente.

## 12. Princípio arquitetural

**WikiStudy define o que estudar e sua prioridade. O estudante define sua disponibilidade e suas revisões. O Timefold organiza as sessões no calendário.**
