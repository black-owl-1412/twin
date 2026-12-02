# Deploying Twin to Azure (configuration only)

`main.bicep` describes a small Azure setup for Twin. It is **not deployed by this project**: it compiles
(`az bicep build`, run in GitHub Actions on every push) and documents how the pieces would fit.

## What it creates

| Resource | Why |
|---|---|
| Container Apps environment + Log Analytics | Runs the two containers; logs go to Log Analytics. |
| `payment-service` Container App (internal ingress) | The demo payment service, reachable only inside the environment. |
| PostgreSQL Flexible Server, Burstable B1ms, database `payments` | payment-service's duplicate-file store. Firewall: Azure services only. |
| `dashboard` Container App (external ingress, IP-restricted) | `twin serve`: the dashboard and its API. |
| Storage account + Azure Files share mounted at `/data` | The runs (`/data/runs`) and `twin-approvals.json`: the folder is the store. |

*Why Container Apps:* Twin already ships containers, Container Apps runs them as they are, and both apps scale to
zero when nobody uses them. *Why one dashboard replica:* two writers to `twin-approvals.json` on a file share would
race.

**Not deployed:** the model. Ollama on CPU in Azure would be slow and costly; the explainer talks to any
OpenAI-compatible endpoint (`LLM_BASE_URL`, `LLM_MODEL`, `LLM_API_KEY`), so CI points it wherever the team runs a
model. The twin *runs* themselves happen in CI (`.gitlab-ci.yml`, `Jenkinsfile`), which needs Docker; the reports
are then copied to the file share for the dashboard.

## Secrets

Nothing secret is in the repository or in `main.bicep`. The one secret, the PostgreSQL password, is a
`@secure()` parameter: it is not logged and not shown in the deployment history. Keep it in Key Vault and read it
at deploy time. Inside Azure it becomes a Container Apps secret, referenced by `secretRef`. The storage account key
is read by the template itself (`listKeys()`) and never leaves Azure.

The CI secrets (`GITLAB_TOKEN`, registry login) live in GitLab masked variables or the Jenkins credentials store,
not here.

## Deploy steps

```bash
az login
az group create --name twin-demo --location westeurope

# Once: keep the database password in Key Vault (the vault name must be globally unique).
az keyvault create --name <vault-name> --resource-group twin-demo
az keyvault secret set --vault-name <vault-name> --name twin-pg-password --value "$(openssl rand -base64 24)"

az deployment group create \
  --resource-group twin-demo \
  --template-file deploy/azure/main.bicep \
  --parameters paymentServiceImage=ghcr.io/<owner>/twin-payment-service:1.0.0 \
               twinImage=ghcr.io/<owner>/twin:1.0.0 \
               allowedIpRange=<your-ip>/32 \
               postgresPassword="$(az keyvault secret show --vault-name <vault-name> --name twin-pg-password --query value -o tsv)"
```

The deployment prints `dashboardUrl`.

**Before sharing the dashboard beyond one IP range:** turn on Container Apps' built-in authentication (Microsoft
Entra ID) for the `dashboard` app (`az containerapp auth microsoft update ...`). Approving a difference changes what
CI lets through, so it should be tied to a named person.

**Cost:** the Burstable database runs all the time (a few euros a month); the two apps scale to zero. Delete
everything with `az group delete --name twin-demo`.
