#!/usr/bin/env bash

# Creates the storage account and the container for the images, and gives you access to them:
# steps 1 and 2 of docs/azure-setup.md, with the same commands.
# Safe to run again: it skips what already exists.
#
# The storage account and container are your own settings, from .env: first copy .env.example to .env
# and fill in AZURE_STORAGE_ENDPOINT with the storage account name you choose. Then:
#
#   ./scripts/setup-azure-storage.sh

set -euo pipefail

# Configuration ("Before you start" in the guide). setup-azure-vm.sh uses the same names.
SUBSCRIPTION=${SUBSCRIPTION:-"Azure for Students"}
RESOURCE_GROUP=${RESOURCE_GROUP:-file-upload-rg}
LOCATION=${LOCATION:-swedencentral}
ROLE="Storage Blob Data Contributor"

# Run from the project folder, wherever the script is started from
cd "$(dirname "$0")/.."

# Read a setting from .env
env_value() {
    sed -n "s/^$1=//p" .env | tail -n 1
}

if [ ! -f .env ]; then
    echo "Create your settings first: cp .env.example .env, and fill in AZURE_STORAGE_ENDPOINT"
    exit 1
fi

ENDPOINT=$(env_value AZURE_STORAGE_ENDPOINT)
STORAGE_ACCOUNT=$(echo "$ENDPOINT" | sed -nE 's#^https://([a-z0-9]{3,24})\.blob\.core\.windows\.net/?$#\1#p')
CONTAINER=$(env_value AZURE_STORAGE_CONTAINER)
CONTAINER=${CONTAINER:-images}

if [ -z "$STORAGE_ACCOUNT" ]; then
    echo "Set AZURE_STORAGE_ENDPOINT in .env to https://<storage account>.blob.core.windows.net, with a name"
    echo "you choose: 3-24 lowercase letters and digits, unique in all of Azure."
    exit 1
fi

# --- Before you start: the Azure CLI, logged in, the right subscription ---

if ! command -v az >/dev/null 2>&1; then
    echo "The Azure CLI is not installed: https://learn.microsoft.com/cli/azure/install-azure-cli"
    exit 1
fi

if ! az account show --output none 2>/dev/null; then
    echo "Log in first: az login"
    exit 1
fi

az account set --subscription "$SUBSCRIPTION"

# --- Step 1: create the storage account ---

if az storage account show --name "$STORAGE_ACCOUNT" --resource-group "$RESOURCE_GROUP" --output none 2>/dev/null; then
    echo "Storage account $STORAGE_ACCOUNT already exists."
else
    if [ "$(az storage account check-name --name "$STORAGE_ACCOUNT" --query nameAvailable --output tsv)" != true ]; then
        echo "The name $STORAGE_ACCOUNT is taken, or not valid (3-24 lowercase letters and digits)."
        echo "Choose another one in AZURE_STORAGE_ENDPOINT in .env."
        exit 1
    fi

    if [ "$(az group exists --name "$RESOURCE_GROUP")" = false ]; then
        echo "Creating resource group $RESOURCE_GROUP..."
        az group create --name "$RESOURCE_GROUP" --location "$LOCATION" --output none
    fi

    echo "Creating storage account $STORAGE_ACCOUNT..."

    # The last two settings: nobody can open the images directly in Azure, and the account's keys
    # don't work, so only Entra ID logins do (see the table in step 1)
    az storage account create \
        --name "$STORAGE_ACCOUNT" \
        --resource-group "$RESOURCE_GROUP" \
        --location "$LOCATION" \
        --sku Standard_LRS \
        --kind StorageV2 \
        --https-only true \
        --min-tls-version TLS1_2 \
        --allow-blob-public-access false \
        --allow-shared-key-access false \
        --output none
fi

STORAGE_ID=$(az storage account show --name "$STORAGE_ACCOUNT" --resource-group "$RESOURCE_GROUP" --query id --output tsv)

# --- Step 2: give yourself access ---

# Owning the subscription lets you manage the account, but not read or write its files: that needs a data role
USER_ID=$(az ad signed-in-user show --query id --output tsv)

if [ "$(az role assignment list --scope "$STORAGE_ID" --role "$ROLE" --query "[?principalId=='$USER_ID'] | length(@)" --output tsv)" = 0 ]; then
    echo "Giving you the role $ROLE..."

    az role assignment create \
        --assignee-object-id "$USER_ID" \
        --assignee-principal-type User \
        --role "$ROLE" \
        --scope "$STORAGE_ID" \
        --output none
fi

# A new role takes a few minutes to apply. Until then, creating the container fails: keep trying.
echo "Creating container $CONTAINER (waits until your role applies, can take a few minutes)..."

MAX_ATTEMPTS=30
RETRY_DELAY=20

for ((attempt = 1; attempt <= MAX_ATTEMPTS; attempt++)); do
    # --auth-mode login: use your Entra ID login instead of a key
    if error=$(az storage container create \
        --name "$CONTAINER" \
        --account-name "$STORAGE_ACCOUNT" \
        --auth-mode login \
        --public-access off \
        --output none 2>&1); then
        break
    fi

    if ((attempt == MAX_ATTEMPTS)); then
        echo "$error"
        echo "Failed to create the container."
        exit 1
    fi

    echo "  Not allowed yet, trying again in $RETRY_DELAY seconds ($attempt/$MAX_ATTEMPTS)..."
    sleep "$RETRY_DELAY"
done

# Check that it works, like in the guide: upload a test file and delete it again
echo "Testing: uploading and deleting a test file..."

az storage blob upload --account-name "$STORAGE_ACCOUNT" --container-name "$CONTAINER" --auth-mode login \
    --name hello.txt --data "hello" --overwrite --no-progress --output none
az storage blob delete --account-name "$STORAGE_ACCOUNT" --container-name "$CONTAINER" --auth-mode login \
    --name hello.txt --output none

# Summary
echo ""
echo "Azure Blob Storage setup completed."
echo ""
echo "Resource group:  $RESOURCE_GROUP"
echo "Storage account: $STORAGE_ACCOUNT"
echo "Container:       $CONTAINER"
echo "Endpoint:        $ENDPOINT"

echo ""
echo "Next: run the app on your machine (step 3):"
echo "  docker compose up -d && ./mvnw spring-boot:run -Dspring-boot.run.profiles=azure"
echo "Or on an Azure VM (step 4): ./scripts/setup-azure-vm.sh"
