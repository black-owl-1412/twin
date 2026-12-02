// Twin on Azure Container Apps: the payment-service demo and the twin dashboard (twin serve).
// Configuration only: it compiles (az bicep build, run in GitHub Actions) but is not deployed by this project.
// Secrets are parameters marked @secure(), given at deploy time; nothing secret is in this file.
// See README.md next to this file for the deploy steps.

@description('Azure region.')
param location string = resourceGroup().location

@description('Prefix for resource names.')
@maxLength(12)
param name string = 'twin'

@description('payment-service image, e.g. ghcr.io/OWNER/twin-payment-service:1.0.0')
param paymentServiceImage string

@description('twin image (twin serve + the built dashboard), e.g. ghcr.io/OWNER/twin:1.0.0')
param twinImage string

@description('Only this IP range may open the dashboard (CIDR), e.g. your office or VPN range.')
param allowedIpRange string

@description('PostgreSQL administrator login.')
param postgresAdmin string = 'twinadmin'

@secure()
@description('PostgreSQL administrator password. Give it at deploy time (from Key Vault, see README.md).')
param postgresPassword string

var suffix = uniqueString(resourceGroup().id)

resource logs 'Microsoft.OperationalInsights/workspaces@2023-09-01' = {
  name: '${name}-logs-${suffix}'
  location: location
  properties: {
    sku: { name: 'PerGB2018' }
    retentionInDays: 30
  }
}

resource env 'Microsoft.App/managedEnvironments@2024-03-01' = {
  name: '${name}-env'
  location: location
  properties: {
    appLogsConfiguration: {
      destination: 'log-analytics'
      logAnalyticsConfiguration: {
        customerId: logs.properties.customerId
        sharedKey: logs.listKeys().primarySharedKey
      }
    }
  }
}

// Burstable B1ms: the cheapest tier, enough for a demo. payment-service stores processed MsgIds here.
resource postgres 'Microsoft.DBforPostgreSQL/flexibleServers@2024-08-01' = {
  name: '${name}-pg-${suffix}'
  location: location
  sku: {
    name: 'Standard_B1ms'
    tier: 'Burstable'
  }
  properties: {
    version: '16'
    administratorLogin: postgresAdmin
    administratorLoginPassword: postgresPassword
    storage: { storageSizeGB: 32 }
    backup: {
      backupRetentionDays: 7
      geoRedundantBackup: 'Disabled'
    }
    highAvailability: { mode: 'Disabled' }
  }
}

resource paymentsDb 'Microsoft.DBforPostgreSQL/flexibleServers/databases@2024-08-01' = {
  parent: postgres
  name: 'payments'
}

// 0.0.0.0 to 0.0.0.0 means "Azure services only", not the internet.
resource allowAzure 'Microsoft.DBforPostgreSQL/flexibleServers/firewallRules@2024-08-01' = {
  parent: postgres
  name: 'AllowAzureServices'
  properties: {
    startIpAddress: '0.0.0.0'
    endIpAddress: '0.0.0.0'
  }
}

// Runs and approvals live in an Azure Files share mounted into twin serve: the folder is the store.
resource storage 'Microsoft.Storage/storageAccounts@2023-05-01' = {
  // Storage account names: 3-24 lowercase letters and digits.
  name: take(replace(toLower('${name}runs${suffix}'), '-', ''), 24)
  location: location
  sku: { name: 'Standard_LRS' }
  kind: 'StorageV2'
  properties: {
    minimumTlsVersion: 'TLS1_2'
    allowBlobPublicAccess: false
    supportsHttpsTrafficOnly: true
  }
}

resource fileService 'Microsoft.Storage/storageAccounts/fileServices@2023-05-01' = {
  parent: storage
  name: 'default'
}

resource runsShare 'Microsoft.Storage/storageAccounts/fileServices/shares@2023-05-01' = {
  parent: fileService
  name: 'twin-data'
  properties: { shareQuota: 5 }
}

resource envStorage 'Microsoft.App/managedEnvironments/storages@2024-03-01' = {
  parent: env
  name: 'twin-data'
  properties: {
    azureFile: {
      accountName: storage.name
      accountKey: storage.listKeys().keys[0].value
      shareName: runsShare.name
      accessMode: 'ReadWrite'
    }
  }
}

// Internal ingress: reachable from inside the environment only.
resource paymentService 'Microsoft.App/containerApps@2024-03-01' = {
  name: '${name}-payment-service'
  location: location
  properties: {
    managedEnvironmentId: env.id
    configuration: {
      ingress: {
        external: false
        targetPort: 8080
      }
      secrets: [
        { name: 'db-password', value: postgresPassword }
      ]
    }
    template: {
      containers: [
        {
          name: 'payment-service'
          image: paymentServiceImage
          resources: { cpu: json('0.5'), memory: '1Gi' }
          env: [
            {
              name: 'DB_URL'
              value: 'jdbc:postgresql://${postgres.properties.fullyQualifiedDomainName}:5432/${paymentsDb.name}?sslmode=require'
            }
            { name: 'DB_USER', value: postgresAdmin }
            { name: 'DB_PASSWORD', secretRef: 'db-password' }
          ]
          probes: [
            {
              type: 'Readiness'
              httpGet: { path: '/actuator/health', port: 8080 }
            }
          ]
        }
      ]
      scale: { minReplicas: 0, maxReplicas: 1 }
    }
  }
}

// The dashboard: external ingress, but only from allowedIpRange, because approving a difference changes what
// CI lets through. Add the platform's built-in sign-in on top for named users (README.md).
resource dashboard 'Microsoft.App/containerApps@2024-03-01' = {
  name: '${name}-dashboard'
  location: location
  properties: {
    managedEnvironmentId: env.id
    configuration: {
      ingress: {
        external: true
        targetPort: 8090
        ipSecurityRestrictions: [
          { name: 'allowed-range', action: 'Allow', ipAddressRange: allowedIpRange }
        ]
      }
    }
    template: {
      containers: [
        {
          name: 'twin'
          image: twinImage
          args: [
            'serve'
            '--host'
            '0.0.0.0'
            '--port'
            '8090'
            '--dashboard'
            '/app/dashboard'
            '--runs'
            '/data/runs'
            '--approvals'
            '/data/twin-approvals.json'
          ]
          resources: { cpu: json('0.25'), memory: '0.5Gi' }
          volumeMounts: [
            { volumeName: 'twin-data', mountPath: '/data' }
          ]
        }
      ]
      volumes: [
        { name: 'twin-data', storageType: 'AzureFile', storageName: envStorage.name }
      ]
      // One replica: two writers to twin-approvals.json on a file share would race.
      scale: { minReplicas: 0, maxReplicas: 1 }
    }
  }
}

output dashboardUrl string = 'https://${dashboard.properties.configuration.ingress.fqdn}'
