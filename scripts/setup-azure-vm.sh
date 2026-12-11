#!/usr/bin/env bash

# Runs the app on an Azure VM: step 4 of docs/azure-setup.md, with the same commands.
# Creates the VM, or uses the one you already have. Gives it access to the storage account,
# installs Docker on it, and starts the app with compose.vm.yml and the image that GitHub Actions built.
# Safe to run again: it skips what is already done, and deploys the newest image.
#
# Before you run it:
#   - your settings in .env, all filled in (copy .env.example to .env). The VM gets a copy.
#   - the storage account: scripts/setup-azure-storage.sh
#   - the image on ghcr.io: push to GitHub, wait for the "Docker image" workflow,
#     and make the package public (step 4f)
#
#   ./scripts/setup-azure-vm.sh
#
# For a VM you already have, set its name when you run it:
#   VM_RESOURCE_GROUP=my-rg VM_NAME=my-vm ./scripts/setup-azure-vm.sh

set -euo pipefail

# Configuration. The first three must match setup-azure-storage.sh.
SUBSCRIPTION=${SUBSCRIPTION:-"Azure for Students"}
RESOURCE_GROUP=${RESOURCE_GROUP:-file-upload-rg}     # The storage account's resource group
LOCATION=${LOCATION:-swedencentral}
VM_RESOURCE_GROUP=${VM_RESOURCE_GROUP:-$RESOURCE_GROUP}
VM_NAME=${VM_NAME:-file-upload-vm}
VM_USER=${VM_USER:-}                                  # Empty: azureuser, or the admin user of your existing VM
VM_SIZE=${VM_SIZE:-Standard_B2s}                      # For a new VM: 2 vCPUs, 4 GB RAM
ROLE="Storage Blob Data Contributor"

# Run from the project folder, wherever the script is started from
cd "$(dirname "$0")/.."

# --- Before you start ---

for tool in az ssh curl; do
    if ! command -v "$tool" >/dev/null 2>&1; then
        echo "$tool is not installed."
        exit 1
    fi
done

# Your settings: .env (see .env.example)
env_value() {
    sed -n "s/^$1=//p" .env | tail -n 1
}

if [ ! -f .env ]; then
    echo "Create your settings first: cp .env.example .env, and fill them in"
    exit 1
fi

# Only the names, not the values: they may be passwords
if grep -q '^[^#].*<' .env; then
    echo "Fill in these settings in .env first: $(grep '^[^#].*<' .env | cut -d= -f1 | tr '\n' ' ')"
    exit 1
fi

APP_IMAGE=$(env_value APP_IMAGE)
STORAGE_ACCOUNT=$(env_value AZURE_STORAGE_ENDPOINT | sed -nE 's#^https://([a-z0-9]+)\.blob\.core\.windows\.net/?$#\1#p')

if [ -z "$STORAGE_ACCOUNT" ]; then
    echo "Set AZURE_STORAGE_ENDPOINT in .env to https://<storage account>.blob.core.windows.net"
    exit 1
fi

if ! az account show --output none 2>/dev/null; then
    echo "Log in first: az login"
    exit 1
fi

az account set --subscription "$SUBSCRIPTION"

STORAGE_ID=$(az storage account show --name "$STORAGE_ACCOUNT" --resource-group "$RESOURCE_GROUP" \
    --query id --output tsv 2>/dev/null || true)

if [ -z "$STORAGE_ID" ]; then
    echo "Storage account $STORAGE_ACCOUNT not found in $RESOURCE_GROUP. Run scripts/setup-azure-storage.sh first."
    exit 1
fi

# --- 4a. Create a new VM, or 4b. use a VM you already have ---

if az vm show --resource-group "$VM_RESOURCE_GROUP" --name "$VM_NAME" --output none 2>/dev/null; then
    echo "Using your existing VM $VM_NAME (4b)."

    VM_USER=${VM_USER:-$(az vm show --resource-group "$VM_RESOURCE_GROUP" --name "$VM_NAME" \
        --query osProfile.adminUsername --output tsv)}

    # Turn on its managed identity (nothing happens if it's already on)
    az vm identity assign --resource-group "$VM_RESOURCE_GROUP" --name "$VM_NAME" --output none

    # A stopped VM has no IP address
    if [ "$(az vm show --show-details --resource-group "$VM_RESOURCE_GROUP" --name "$VM_NAME" \
        --query powerState --output tsv)" != "VM running" ]; then
        echo "Starting the VM..."
        az vm start --resource-group "$VM_RESOURCE_GROUP" --name "$VM_NAME" --output none
    fi
else
    VM_USER=${VM_USER:-azureuser}

    if [ "$(az group exists --name "$VM_RESOURCE_GROUP")" = false ]; then
        az group create --name "$VM_RESOURCE_GROUP" --location "$LOCATION" --output none
    fi

    echo "Creating VM $VM_NAME (4a, takes a few minutes)..."

    # Ubuntu 24.04 LTS. --assign-identity turns on the VM's managed identity.
    az vm create \
        --resource-group "$VM_RESOURCE_GROUP" \
        --name "$VM_NAME" \
        --location "$LOCATION" \
        --image Canonical:ubuntu-24_04-lts:server:latest \
        --size "$VM_SIZE" \
        --admin-username "$VM_USER" \
        --generate-ssh-keys \
        --public-ip-sku Standard \
        --assign-identity \
        --output none
fi

VM_USER=${VM_USER:-azureuser}   # If the existing VM doesn't say who its admin user is

# --- 4c. Give the VM access to the storage account, and open port 80 ---

VM_PRINCIPAL_ID=$(az vm show --resource-group "$VM_RESOURCE_GROUP" --name "$VM_NAME" --query identity.principalId --output tsv)

if [ "$(az role assignment list --scope "$STORAGE_ID" --role "$ROLE" --query "[?principalId=='$VM_PRINCIPAL_ID'] | length(@)" --output tsv)" = 0 ]; then
    echo "Giving the VM the role $ROLE..."

    # A managed identity is a kind of service principal
    az role assignment create \
        --assignee-object-id "$VM_PRINCIPAL_ID" \
        --assignee-principal-type ServicePrincipal \
        --role "$ROLE" \
        --scope "$STORAGE_ID" \
        --output none
fi

# Anyone who knows the IP can then open the app, and it has no login: only do this on a test VM
echo "Opening port 80..."
az vm open-port --resource-group "$VM_RESOURCE_GROUP" --name "$VM_NAME" --port 80 --priority 1010 --output none

VM_IP=$(az vm show --show-details --resource-group "$VM_RESOURCE_GROUP" --name "$VM_NAME" --query publicIps --output tsv)

if [ -z "$VM_IP" ]; then
    echo "The VM has no public IP address, so this script can't reach it."
    exit 1
fi

# Run a command on the VM. accept-new trusts the VM's key the first time, without asking.
# BatchMode makes SSH fail instead of asking for a password.
on_vm() {
    ssh -o StrictHostKeyChecking=accept-new -o BatchMode=yes -o ConnectTimeout=10 "$VM_USER@$VM_IP" "$@"
}

# Run the script read from stdin on the VM (sent as the command, like ssh host 'command1; command2')
on_vm_script() {
    on_vm "$(cat)"
}

echo "Connecting: ssh $VM_USER@$VM_IP..."

for _ in $(seq 1 30); do
    on_vm true 2>/dev/null && break   # A new VM needs a moment before it accepts SSH
    sleep 5
done

if ! on_vm true; then   # Still not working: this time SSH shows why
    echo "Can't log in to the VM with SSH. For a VM you already have, check VM_USER and that your SSH key is on it."
    exit 1
fi

# --- 4d. Check the identity from the VM ---

echo "Checking the VM's managed identity (4d)..."

TOKEN_URL='http://169.254.169.254/metadata/identity/oauth2/token?api-version=2018-02-01&resource=https://storage.azure.com/'

for attempt in $(seq 1 6); do
    # Ask for a token, the same way the app will. Only checks the answer, so the token isn't shown.
    if [[ $(on_vm "curl -s -H Metadata:true '$TOKEN_URL'") == *access_token* ]]; then
        break
    fi

    if [ "$attempt" = 6 ]; then
        echo "The VM can't get a token for its managed identity. See 4b and 4d in the guide."
        exit 1
    fi

    sleep 10   # A managed identity that was just turned on can take a moment
done

# --- 4e. Install Docker on the VM (skipped if it's already there) ---

if on_vm 'docker compose version' >/dev/null 2>&1; then
    echo "Docker is already installed (4e)."
else
    echo "Installing Docker (4e, takes a minute or two)..."

    # The guide's commands (from Docker's official guide), with -y so they don't ask questions
    on_vm_script <<'EOF'
set -euo pipefail

# A new VM installs updates the first time it starts: wait until that's done, so apt is free
if command -v cloud-init >/dev/null; then sudo cloud-init status --wait >/dev/null || true; fi

# LC_ALL: SSH from a Mac passes on the Mac's language setting, which Ubuntu often lacks (gives perl warnings)
apt_get() {
    sudo DEBIAN_FRONTEND=noninteractive LC_ALL=C.UTF-8 apt-get -qq -y -o DPkg::Lock::Timeout=300 "$@" >/dev/null
}

# Add Docker's official GPG key:
apt_get update
apt_get install ca-certificates curl
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc

# Add the repository to Apt sources:
sudo tee /etc/apt/sources.list.d/docker.sources >/dev/null <<SOURCES
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: $(. /etc/os-release && echo "${UBUNTU_CODENAME:-$VERSION_CODENAME}")
Components: stable
Architectures: $(dpkg --print-architecture)
Signed-By: /etc/apt/keyrings/docker.asc
SOURCES

apt_get update

# Install Docker, including the docker compose plugin
apt_get install docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin

# Let your user run docker without sudo (applies from the next login, which is the next ssh command)
sudo usermod -aG docker "$USER"
EOF
fi

# docker info needs a running Docker engine, and permission to use it
for attempt in $(seq 1 10); do
    on_vm 'docker info' >/dev/null 2>&1 && break

    if [ "$attempt" = 10 ]; then
        echo "$VM_USER can't use Docker on the VM: see ssh $VM_USER@$VM_IP 'docker info'"
        echo "If it says permission denied, run: ssh $VM_USER@$VM_IP 'sudo usermod -aG docker \$USER'"
        exit 1
    fi

    sleep 2   # Docker may still be starting
done

# --- 4g. Start the app on the VM ---

echo "Starting the app with $APP_IMAGE (4g)..."

# A compose.yml or .env on the VM that isn't from this project may be yours: don't overwrite it
if on_vm '(test -f compose.yml && ! grep -q compose.vm.yml compose.yml) ||
          (test -f .env && ! grep -q AZURE_STORAGE_ENDPOINT .env)'; then
    echo "The VM already has a compose.yml or .env that isn't from this project. Move it away and run the script again."
    exit 1
fi

# Copy compose.vm.yml and your .env to the VM, like step 4g. .env has passwords: only you may read it there.
on_vm 'cat > compose.yml' < compose.vm.yml
on_vm 'umask 077 && cat > .env && chmod 600 .env' < .env

# Download the newest images, then replace the containers whose image changed
if ! on_vm 'docker compose pull --quiet'; then
    echo ""
    echo "Couldn't download the images (see above). Check APP_IMAGE in .env, that the \"Docker image\""
    echo "workflow has run on GitHub (the Actions tab), and that the package is public (step 4f)."
    exit 1
fi

on_vm 'docker compose up -d'

echo "Waiting for the app to start (the first time, MySQL sets itself up first)..."

for _ in $(seq 1 60); do
    if curl --silent --fail --output /dev/null --max-time 5 "http://$VM_IP/"; then
        echo ""
        echo "The app is running: http://$VM_IP"
        echo ""
        echo "VM:        $VM_NAME (ssh $VM_USER@$VM_IP)"
        echo "Image:     $APP_IMAGE"
        echo "Identity:  $VM_PRINCIPAL_ID ($ROLE on $STORAGE_ACCOUNT)"
        echo ""
        echo "A new role can take a few minutes to apply: until then, uploads fail."
        echo "To deploy a new version: push to GitHub, wait for the workflow, and run this script again."
        echo "It also copies compose.vm.yml and .env again, so changes to them apply too."
        echo ""
        echo "The VM costs money while it runs. Stop it with:"
        echo "  az vm deallocate --resource-group $VM_RESOURCE_GROUP --name $VM_NAME"
        exit 0
    fi
    sleep 5
done

echo "The app didn't answer. See its log: ssh $VM_USER@$VM_IP 'docker compose logs app'"
exit 1
