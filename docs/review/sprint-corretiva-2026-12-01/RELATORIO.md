# Sprint corretiva 2026-12-01 — OS, consultas CNPJ/CEP e documentos

Branch `fix/workshop-os-customer-registration`, a partir de `release/supabase-cloud` (produção, migration V27).

## Causa raiz

| Bug | Causa raiz |
|---|---|
| BUG-001 — OS #4 não finaliza | A regra de cobrança (DR-0015, F-02) exige ao menos um item cuja versão **corrente apresentada** tenha decisão `APPROVE`. Nada impede a OS de entrar em execução sem essa decisão (DR-0012 permite "Iniciar execução" e movimentação manual), então a primeira barreira é a finalização. A recusa estava certa; faltava dizer **o que** faltava e levar o operador até lá. A situação real da OS #4 em produção não foi lida (sem acesso ao banco nesta sessão): o script `os-4-diagnostico-somente-leitura.sql` responde em transação `READ ONLY`. |
| BUG-002 — CNPJ não preenche | **Não existia integração.** A auditoria de 2026-11-17 já registrava "Consulta de CNPJ: não implementada". Além disso a CSP de produção (`connect-src 'self'`) bloquearia chamadas do navegador à BrasilAPI. |
| BUG-003 — CEP não preenche | **Não existia integração** de CEP. Mesma restrição de CSP. |
| BUG-004 — CPF/CNPJ | Cliente: `normalizeDocument` recusava qualquer letra e o `CHECK` do banco só aceitava CNPJ numérico — o CNPJ alfanumérico era impossível; dígito verificador não era conferido; a busca descartava letras. O frontend usava `digits()` (remove letras) e não tinha máscara. A decisão pública do orçamento tinha a mesma restrição. Fornecedor já aceitava alfanumérico, mas a normalização descartava em silêncio qualquer caractere. |
| BUG-005 — mensagem duplicada | Em `WorkflowActions`, `run()` gravava o erro no card "Fluxo" **e** relançava; o `ConfirmAction` capturava e mostrava de novo. O erro também sobrevivia à regularização, e "Iniciar execução"/"Mover" aceitavam cliques repetidos. |

## O que mudou

- **Núcleo compartilhado** (`erp.shared.document.TaxIds`): normalização estrita (só `.` `/` `-` e espaços saem; letras do CNPJ ficam e viram maiúsculas; outro caractere é recusado), validação oficial de DV (inclusive alfanumérico) e máscara. CRM, Compras e Orçamento usam a mesma regra.
- **Cliente**: documento normalizado e conferido ao cadastrar e sempre que muda; cadastro antigo com DV inválido continua editável enquanto o documento não muda. Busca por documento com ou sem máscara, inclusive alfanumérico.
- **Migration `V27_1`**: o `CHECK` do cliente e o da evidência da decisão pública passam a aceitar `^[0-9A-Z]{12}[0-9]{2}$` para CNPJ. Não altera dados.
- **Módulo `lookup`**: `GET /api/lookups/cnpj/{cnpj}` (BrasilAPI) e `GET /api/lookups/cep/{cep}` (BrasilAPI v2 + ViaCEP de reserva). Endereços fixos em configuração, timeout (3 s conexão, 6 s leitura), cache de 30 min, 400/404/429/503 com mensagem amigável, CPF nunca sai, documento mascarado no log. Exige `CRM_MANAGE` ou `PURCHASE_SUPPLIER_MANAGE`. Endereço incompleto da Receita é completado pelo CEP **só nos campos ausentes**.
- **OS**: `GET /api/work-orders/{id}/quotes/billing-readiness` diz se pode finalizar e por quê (sem orçamento, não apresentado, aguardando decisão, todos recusados, aprovação substituída). A recusa da finalização usa o mesmo texto. Nenhuma validação foi removida e nada é aprovado automaticamente.
- **Frontend**: máscara com cursor preservado (CPF, CNPJ alfanumérico, CEP), consulta automática ao completar, sem duplicar, com nova tentativa, sem sobrescrever o que o operador digitou, foco no número; OS com uma única orientação e atalho "Regularizar orçamento", sem botão de finalizar enquanto não houver base, erro que some quando a OS muda e bloqueio de clique repetido.

Garantia, cortesia e retrabalho: não há regra própria. O caminho existente (DR-0015, interpretação 2) é aprovar com desconto integral — o recebível nasce zerado e quitado. A tela da OS orienta isso; nenhuma regra nova foi criada.

## Testes (resultados reais)

- Frontend: 29 arquivos, **275 testes, todos passando**; `tsc --noEmit`, `oxlint` e `vite build` sem erro.
- Backend local (Windows, sem Docker): 299 testes, **0 falhas**; 29 classes de integração com Testcontainers não sobem sem Docker e ficam para o CI.
- Novos: `TaxIdsTest`, `CustomerDocumentTest`, `CustomerSearchDocumentTest`, `RegistryLookupServiceTest`, `JsonHttpProviderTest` (servidor HTTP local: 404, 429, 502, JSON inválido, timeout, conexão recusada, `erro` do ViaCEP), readiness em `QuoteBillingServiceTest`, mensagens em `FinanceDomainTest`; integração (CI): `LookupIntegrationTest`, novos casos em `Task0009…` e `Task0015…` (readiness por cenário, aprovação parcial, finalização repetida sem segundo recebível).
- Testes de integração que criavam clientes com CPF/CNPJ fictícios sem DV válido passaram a usar documentos sintéticos válidos (`support/TestDocuments`).

## Validação no navegador (ambiente local de teste)

Backend da branch + PostgreSQL 18 descartável (migrado do zero até `27.1`) + frontend Vite; dados sintéticos.

1. `01` — OS #4 em execução sem decisão: uma única orientação ("2 itens aguardando decisão") e botão "Regularizar orçamento"; sem "Finalizar".
2. `02` — decisão interna registrada (reparo aprovado, kit reprovado): a orientação some e "Finalizar OS" aparece.
3. `03` — OS finalizada; recebível em aberto de R$ 350,00 (só o item aprovado). Nova chamada de finalização: 409; no banco, 1 recebível e 1 linha.
4. `04` — CNPJ público consultado na BrasilAPI pelo backend: razão social, telefone, CEP, logradouro com tipo, número, complemento, bairro, cidade e quadro da Receita.
5. `05` — CPF digitado `390533447-05` exibido `390.533.447-05`; CEP `01001000` → `01001-000`, endereço preenchido, foco em "Número".
6. `06` — busca encontra o cliente por `390.533.447-05` e por `39053344705`; banco guarda `39053344705`.

## Deploy e rollback

Deploy (só com autorização): merge do PR em `release/supabase-cloud` → Render publica API e web; o Flyway aplica `V27_1` (dois `ALTER TABLE … CHECK`, sem reescrita de dados). Conferir `/actuator/health`, `select version from flyway_schema_history order by installed_rank desc limit 1` = `27.1`, uma consulta de CEP e a tela da OS #4.

Rollback: reverter o merge e republicar. `V27_1` só **amplia** o que o `CHECK` aceita; o código anterior convive com ela. Se for preciso voltar o `CHECK`, primeiro confirmar que não há CNPJ alfanumérico gravado (`select count(*) from crm.customer where document ~ '[A-Z]'`) e então criar uma migration nova — nunca editar ou apagar a `V27_1`.

**Atenção ao promover a `main`:** a `main` usa V28–V32. Em produção a `V27_1` roda antes delas, na ordem natural. Bancos de desenvolvimento que já aplicaram V28+ precisam de `spring.flyway.out-of-order=true` uma vez (ou banco novo). Esta correção precisa ser levada também para a `main`.

## Segunda rodada (revisão do PR #41)

### CI da primeira versão do PR
566 testes no CI, 3 problemas, todos corrigidos:

| Check | Causa raiz | Correção |
|---|---|---|
| `dependency-scan` | Alerta novo de severidade alta no `react-router` 7.18.3 (GHSA-2rq8-3rm6-2w8f, GHSA-qhgm-jj2j-75wj, GHSA-mjj8-rxh9-q8f5), publicado depois do último CI verde; sem relação com o código do PR. | `react-router-dom` 7.18.3 → 7.18.7. `npm audit`: 0 vulnerabilidades. OSV do Maven: limpo. |
| `test` — `Task0008…postgresRejectsDecisionsOutsideTheSubmissionRevision` | O novo `CHECK` de caracteres da decisão pública também validava o tamanho; o PostgreSQL avalia as restrições por nome, então `…_digits` disparava antes de `…_length`. | `V27_1` (ainda não aplicada em produção): o `CHECK` cuida só dos caracteres; o tamanho continua com `ck_quote_submission_document_length`. |
| `test` — `MigrationUpgradeFromProductionIntegrationTest` (1 falha, 1 erro) | O teste lia versões com `max(version::int)` e só reconhecia `V<inteiro>__`; `27.1` quebra o cast. | Teste usa `MigrationVersion` do Flyway e a ordem de instalação. Mesmo defeito corrigido em `scripts/ops/rollback-v22-v25.sql` (`version::int` daria erro) e `rehearse-promotion.sh`. |

### Flyway (verificado com o Flyway 12 do projeto em PostgreSQL 18 local)
1. Banco na V27 (estado de produção) com dados → deploy aplica só a `27.1`, sem falha; checksums V1–V27 inalterados.
2. Aplicativo anterior (só conhece V1–V27) valida e sobe sobre o banco na 27.1: `migrated=0`, sem erro.
3. Promoção futura da `main` por cima: aplica V28–V32 na ordem `27.1,28,29,30,31,32`, sem `out-of-order`.
4. Banco de desenvolvimento que já tem V28–V32: recusa a 27.1 sem `out-of-order` e aceita com ele.
5. `rollback-v22-v25.sql` roda num banco na 27.1 e a reaplicação volta à 27.1.

O histórico **real** de produção não foi lido. `flyway-producao-somente-leitura.sql` compara versão a versão com os checksums esperados (testado no banco simulado).

### Cadastro
- Troca de um CEP já preenchido substitui logradouro, bairro, cidade e UF, inclusive o endereço salvo de um cliente em edição, e **limpa** o que o novo CEP não informa (CEP geral de município). Número e complemento ficam. Digitar o CEP pela primeira vez continua sem sobrescrever o que o operador já escreveu.
- Edição PF e PJ: nada é consultado ao abrir; mudar o documento ou o CEP dispara a consulta. Na edição de PJ, o CNPJ novo só completa campos vazios.
- Textos da Receita são cortados nos limites do cadastro (complementos longos impediam salvar).
- O cliente HTTP da consulta não segue redirecionamento (a chamada nunca sai para host não configurado); BrasilAPI e ViaCEP respondem 200 direto (conferido ao vivo).

### Documentos e duplicidade (API real, banco local)
`529.982.247-25`, `529982247-25`, ` 52998224725 ` e `529.982.24725` → 409 `CUSTOMER_DOCUMENT_ALREADY_EXISTS` contra o `52998224725` gravado. `529#982.247-25` → 400; DV errado → 400. A busca encontra com e sem máscara.
Registros antigos formatados não existem: o `CHECK` do cliente exige só dígitos desde a V4 e o do fornecedor desde a V22; a seção 4 do SQL de produção confirma.

### Finalização (API real, banco local)
OS com peça em estoque, baixa na finalização, 6 cliques simultâneos na mesma sessão: 1×200 e 5×409. Por OS: 1 recebível (R$ 180,00) e 1 baixa de estoque (2 un; saldo 10 → 8). O bloqueio é `PESSIMISTIC_WRITE` na OS, mais os índices únicos `uq_stock_movement_work_order_item` e do recebível por OS.

### Desktop e mobile
375 px (`07`, `08`) e 1024 px (`09`): sem rolagem horizontal, uma única mensagem na OS, botão de regularizar visível, formulário PJ preenchido e troca de CEP correta.
