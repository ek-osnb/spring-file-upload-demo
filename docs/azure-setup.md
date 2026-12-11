# Azure setup: Blob Storage, logging in and a VM

This guide sets up everything the app needs in Azure, by hand, one step at a time:

1. A storage account with a container for the images
2. Access for yourself, so you can run the app on your own machine
3. Running the app on your own machine, with the images in Azure
4. A VM that runs the app in Docker: a new VM, or one you already have

**No keys or passwords in the code or on the VM.** The storage account doesn't accept keys at all. Everything logs in with
Entra ID (Azure's login system): on your machine with your `az login`, on the VM with the VM's own
*managed identity*. In the code, `DefaultAzureCredential` (see `AzureStorageConfig`) finds whichever login
is available, so the code is the same everywhere. The app only uses Azure Blob Storage with the Spring
profile `azure` (step 3). GitHub Actions builds the app's Docker image, and the VM pulls it from GitHub
Container Registry.

```
Your machine ── az login ───────────┐
                                     ├──▶ storage account ──▶ container "images" ──▶ 3f2a9c1e-….png
Azure VM ────── managed identity ───┘
  └─ Docker: app + MySQL
```

## Or let the scripts do it

Steps 1, 2 and 4 are also in two scripts, with the same commands. They skip what already exists, so you
can run them again. They read your settings from `.env` (step 3), so create that first: `cp .env.example .env`.

- **`./scripts/setup-azure-storage.sh`** does steps 1 and 2: the storage account, the container and your
  access. It needs the Azure CLI, `az login`, and `AZURE_STORAGE_ENDPOINT` in `.env`, with a storage
  account name you choose.
- **`./scripts/setup-azure-vm.sh`** does step 4: it creates the VM (or uses the one you have), gives it
  access, installs Docker and starts the app. Run it again to deploy a new version. It needs all of `.env`
  filled in, the storage account (the script above) and the app's image on `ghcr.io`, made public (4f).

The scripts use the names from *Before you start* below, except the storage account, which comes from
`.env`. To use other names, set them when you start a script, and give both scripts the same ones.
`SUBSCRIPTION` works the same way. For a VM you already have, also set `VM_RESOURCE_GROUP` and `VM_NAME`:

```bash
RESOURCE_GROUP=my-rg LOCATION=westeurope ./scripts/setup-azure-storage.sh
RESOURCE_GROUP=my-rg LOCATION=westeurope VM_RESOURCE_GROUP=my-vm-rg VM_NAME=my-vm ./scripts/setup-azure-vm.sh
```

The scripts only do what the steps below describe, so read the steps anyway: they explain why.

## Before you start

Install the [Azure CLI](https://learn.microsoft.com/cli/azure/install-azure-cli) and Docker, and put the
project in a GitHub repository (for step 4). Then log in to Azure and choose your subscription:

```bash
az login
az account set --subscription "Azure for Students"
```

Pick names and store them in variables. All commands below use them, so run everything in the same
terminal (in a new terminal, set the variables again).

```bash
RESOURCE_GROUP=file-upload-rg
LOCATION=swedencentral
STORAGE_ACCOUNT=fileuploaddemoek   # Unique in all of Azure: 3-24 lowercase letters and digits
CONTAINER=images
```

Check that the storage account name is still free (should print `true`):

```bash
az storage account check-name --name $STORAGE_ACCOUNT --query nameAvailable
```

## 1. Create the storage account

```bash
az group create --name $RESOURCE_GROUP --location $LOCATION

az storage account create \
    --name $STORAGE_ACCOUNT \
    --resource-group $RESOURCE_GROUP \
    --location $LOCATION \
    --sku Standard_LRS \
    --kind StorageV2 \
    --https-only true \
    --min-tls-version TLS1_2 \
    --allow-blob-public-access false \
    --allow-shared-key-access false
```

The last two settings are the important ones:

| Setting                            | Why                                                                                                   |
|------------------------------------|-------------------------------------------------------------------------------------------------------|
| `--allow-blob-public-access false` | Nobody can open the images directly in Azure. The app serves them through `/api/images/{id}`.         |
| `--allow-shared-key-access false`  | The account's keys (and connection strings) don't work. Only Entra ID logins do, so no secret can leak. |

## 2. Give yourself access

Owning the subscription lets you *manage* the storage account, but not read or write the files in it.
That needs a separate *data* role: **Storage Blob Data Contributor**.

```bash
USER_ID=$(az ad signed-in-user show --query id -o tsv)
STORAGE_ID=$(az storage account show --name $STORAGE_ACCOUNT --resource-group $RESOURCE_GROUP --query id -o tsv)

az role assignment create \
    --assignee-object-id $USER_ID \
    --assignee-principal-type User \
    --role "Storage Blob Data Contributor" \
    --scope $STORAGE_ID
```

New role assignments take a few minutes to apply. Then create the container:

```bash
az storage container create \
    --name $CONTAINER \
    --account-name $STORAGE_ACCOUNT \
    --auth-mode login \
    --public-access off
```

`--auth-mode login` makes the CLI use your Entra ID login instead of a key. If the command fails with
`AuthorizationPermissionMismatch`, the role hasn't applied yet: wait a minute and try again.

Check that it works by uploading, listing and deleting a test file:

```bash
az storage blob upload --account-name $STORAGE_ACCOUNT --container-name $CONTAINER --auth-mode login \
    --name hello.txt --data "hello"
az storage blob list --account-name $STORAGE_ACCOUNT --container-name $CONTAINER --auth-mode login \
    --output table
az storage blob delete --account-name $STORAGE_ACCOUNT --container-name $CONTAINER --auth-mode login \
    --name hello.txt
```

## 3. Run the app on your machine

By default the app stores the images on disk (`LocalFileStorage`). It only uses Azure Blob Storage
(`AzureBlobFileStorage`) when the **Spring profile `azure`** is active. The profile also makes Spring read
`src/main/resources/application-azure.properties`, on top of `application.properties`.

Your storage account isn't in the code: `application-azure.properties` takes it from the environment
variable `AZURE_STORAGE_ENDPOINT`, or from a `.env` file in the project folder. Create `.env` from the example:

```bash
cp .env.example .env
```

Fill in your storage account (the rest of the file is for the VM, step 4). Write the values without quotes:

```properties
AZURE_STORAGE_ENDPOINT=https://<your storage account>.blob.core.windows.net
AZURE_STORAGE_CONTAINER=images
```

`.env` is in `.gitignore`, so your own settings don't end up in git.

Start MySQL, and the app with the `azure` profile:

```bash
docker compose up -d
./mvnw spring-boot:run -Dspring-boot.run.profiles=azure
```

In your IDE, add the environment variable `SPRING_PROFILES_ACTIVE=azure` to the run configuration instead
(with the project folder as working directory, so the app finds `.env`).

Upload an image on <http://localhost:8080>, then list the blobs again (step 2): there is a new file named
like `3f2a9c1e-….png`.

There is nothing to configure for the login: `DefaultAzureCredential` asks the Azure CLI on your machine
for a token, so it works as long as you have run `az login`.

> Running the app **in Docker on your own machine** doesn't work with Azure: the container can't see your
> `az login`. On your machine, run the app with `./mvnw`. Docker is for the VM.

## 4. Run the app on an Azure VM

The VM logs in with a **managed identity**: an Entra ID identity that belongs to the VM. Programs on the VM,
including Docker containers, can get tokens for it from Azure without any password. You give that identity
the same role you gave yourself in step 2.

```bash
VM_RESOURCE_GROUP=$RESOURCE_GROUP   # Or the resource group of your existing VM
VM_NAME=file-upload-vm              # Or the name of your existing VM
VM_USER=azureuser                   # The user you log in to the VM with
```

Do **4a** for a new VM, or **4b** if you already have one. Then continue with 4c.

### 4a. Create a new VM

```bash
az vm create \
    --resource-group $VM_RESOURCE_GROUP \
    --name $VM_NAME \
    --location $LOCATION \
    --image Canonical:ubuntu-24_04-lts:server:latest \
    --size Standard_B2s \
    --admin-username $VM_USER \
    --generate-ssh-keys \
    --public-ip-sku Standard \
    --assign-identity
```

- The image is Ubuntu 24.04 LTS. `--assign-identity` turns on the VM's managed identity.
- `--generate-ssh-keys` uses your SSH key in `~/.ssh`, or creates one.
- If `Standard_B2s` isn't available, list the sizes you can use:
  `az vm list-skus --location $LOCATION --size Standard_B --output table` (pick one without restrictions).

### 4b. Use a VM you already have

Check these first:

- **It has a managed identity.** Turn on its system-assigned identity (nothing happens if it's already on):
  ```bash
  az vm identity assign --resource-group $VM_RESOURCE_GROUP --name $VM_NAME
  ```
  In the portal: the VM → *Security* → *Identity* → *System assigned* → *On*.
- **It's in the same Entra ID tenant as the storage account.** A different resource group or subscription is fine.
- **You may change it.** Turning on the identity needs the *Owner* or *Virtual Machine Contributor* role on the VM.
  If someone else manages the VM, ask them to do this step.
- **If it uses a user-assigned identity** instead of a system-assigned one, assign the role to that identity in 4c,
  and tell the app which identity to use by adding `AZURE_CLIENT_ID: <the identity's client id>` under
  `environment` in `compose.vm.yml` (4g).

### 4c. Give the VM access to the storage account

```bash
VM_PRINCIPAL_ID=$(az vm show --resource-group $VM_RESOURCE_GROUP --name $VM_NAME --query identity.principalId -o tsv)

az role assignment create \
    --assignee-object-id $VM_PRINCIPAL_ID \
    --assignee-principal-type ServicePrincipal \
    --role "Storage Blob Data Contributor" \
    --scope $STORAGE_ID
```

A managed identity is a kind of *service principal*, hence `ServicePrincipal`. In the portal: the storage
account → *Access control (IAM)* → *Add role assignment* → *Storage Blob Data Contributor* → *Managed identity*
→ select the VM.

Open port 80, so you can reach the app from your browser. This makes it reachable for **anyone** who knows
the IP, and the app has no login, so only do this on a test VM:

```bash
az vm open-port --resource-group $VM_RESOURCE_GROUP --name $VM_NAME --port 80 --priority 1010
```

### 4d. Check the identity from the VM

```bash
VM_IP=$(az vm show --show-details --resource-group $VM_RESOURCE_GROUP --name $VM_NAME --query publicIps -o tsv)
ssh $VM_USER@$VM_IP
```

On the VM, ask for a token, the same way the app will:

```bash
curl -s -H Metadata:true "http://169.254.169.254/metadata/identity/oauth2/token?api-version=2018-02-01&resource=https://storage.azure.com/"
```

JSON with an `access_token` means it works. `169.254.169.254` is Azure's *Instance Metadata Service*: an
address that only exists inside the VM (and its containers), where `DefaultAzureCredential` gets the VM's
tokens from. An error like `Identity not found` means the identity is off (see 4b).

### 4e. Install Docker on the VM

Skip this if `docker compose version` already works on the VM.

These are the steps from Docker's official guide for Ubuntu, which installs Docker from Docker's own `apt`
repository: <https://docs.docker.com/engine/install/ubuntu/#install-using-the-repository>.
For other Linux distributions, see <https://docs.docker.com/engine/install/>.

Set up Docker's `apt` repository:

```bash
# Add Docker's official GPG key:
sudo apt update
sudo apt install ca-certificates curl
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc

# Add the repository to Apt sources:
sudo tee /etc/apt/sources.list.d/docker.sources <<EOF
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: $(. /etc/os-release && echo "${UBUNTU_CODENAME:-$VERSION_CODENAME}")
Components: stable
Architectures: $(dpkg --print-architecture)
Signed-By: /etc/apt/keyrings/docker.asc
EOF

sudo apt update
```

Install Docker, including the `docker compose` plugin, and check that it works:

```bash
sudo apt install docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo docker run hello-world
```

Finally, let your user run `docker` without `sudo` (from Docker's
[post-installation steps](https://docs.docker.com/engine/install/linux-postinstall/)). Members of the
`docker` group effectively have root rights on the VM, so only add users you trust:

```bash
sudo usermod -aG docker $USER
exit   # Log out: the change applies from your next login
```

### 4f. Let GitHub Actions build the image

You don't build the image yourself. The workflow in `.github/workflows/docker-image.yml` builds it on GitHub
every time you push, and stores it in GitHub Container Registry (`ghcr.io`), GitHub's registry for Docker
images. The VM then pulls it from there:

```
git push ──▶ GitHub Actions builds the image ──▶ ghcr.io/<owner>/<repository> ──▶ docker pull ── Azure VM
```

- **Tests first.** The workflow first runs the tests, with a MySQL of its own, and only builds the image
  if they pass.
- **No token to create.** The workflow logs in to `ghcr.io` with the `GITHUB_TOKEN` that GitHub gives every
  workflow run. `permissions: packages: write` in the workflow allows it to push.
- **The image name** is `ghcr.io/<owner>/<repository>` in lowercase, for example
  `ghcr.io/ek-osnb/spring-file-upload-demo`.
- **The tag** says which branch it was built from: `latest` is the newest build of `main`, and every other
  branch gets its own tag, with `/` replaced by `-` (`feat/azure-blob-storage` → `feat-azure-blob-storage`).
- **It runs on any 64-bit VM:** the image is built for both `amd64` (Intel/AMD) and `arm64` (ARM) processors.

**Push and wait for the build:**

```bash
git push
```

On GitHub, open the repository's *Actions* tab and wait until the *Docker image* run is green. The first run
takes a few minutes. You can also start it by hand there: *Docker image* → *Run workflow*.

**Make the image public (once).** New images on `ghcr.io` are private, even if the repository is public.
A public image can be pulled without logging in, so the VM needs no GitHub token. After the first run, open
the image on GitHub (the repository page → *Packages*, on the right) → *Package settings* → *Change
visibility* → *Public*, and confirm by typing the package name.

> Anyone can download a public image. That's fine here: it contains the app and its `.properties` files,
> but no secrets. Your own settings are in `.env`, which isn't part of the image. One more reason to never put secrets in the code.
>
> To keep the image private instead, run `docker login ghcr.io` on the VM with a GitHub personal access token
> (classic) that has only the `read:packages` scope. That token is then stored on the VM.

### 4g. Start the app on the VM

The project has a compose file for the VM: `compose.vm.yml`. It runs the app and MySQL. (`compose.yml` is
for your own machine, and only starts MySQL.) It has none of your own settings: the `${...}` values come
from a `.env` file in the same folder, which Docker Compose reads by itself. The lines that matter for the app:

```yaml
    image: ${APP_IMAGE:?Set APP_IMAGE in .env}
    environment:
      SPRING_PROFILES_ACTIVE: azure
      AZURE_STORAGE_ENDPOINT: ${AZURE_STORAGE_ENDPOINT:?Set AZURE_STORAGE_ENDPOINT in .env}
      SPRING_DATASOURCE_URL: jdbc:mysql://db:3306/file_upload_demo
```

- **`SPRING_PROFILES_ACTIVE: azure`** turns on the `azure` profile (step 3), so the images go to Azure Blob
  Storage. There are no Azure keys or secrets: the app logs in with the VM's managed identity.
- **`${NAME:?message}`** takes `NAME` from `.env`, and stops with the message if it isn't set.
- **`SPRING_DATASOURCE_URL`**: inside a container, `localhost` is the container itself, so the app reaches
  MySQL by its service name, `db`.

Fill in the rest of your `.env` (step 3):

- **`APP_IMAGE`**: the image from 4f, in lowercase, e.g. `ghcr.io/ek-osnb/spring-file-upload-demo:latest`.
  `:latest` is the newest build of `main`; to run another branch, use its tag, e.g. `:feat-azure-blob-storage`.
- **`MYSQL_ROOT_PASSWORD`** and **`MYSQL_PASSWORD`**: passwords you choose for MySQL on the VM. MySQL only
  sets them the first time it starts, so choose them before you start it.

On your machine, in the project folder, copy both files to the VM and start it. `chmod 600` makes `.env`
readable only for you, because it holds passwords:

```bash
scp compose.vm.yml $VM_USER@$VM_IP:compose.yml
scp .env $VM_USER@$VM_IP:.env
ssh $VM_USER@$VM_IP 'chmod 600 .env && docker compose up -d'
```

Compose pulls the app from `ghcr.io` and MySQL from Docker Hub. Open `http://<VM_IP>` in your browser.
The first start takes a little longer, because MySQL sets itself up.

**To deploy a new version**, push your changes and wait for the *Docker image* run in the *Actions* tab
(4f). Then download the new image and replace the app container with it:

```bash
ssh $VM_USER@$VM_IP 'docker compose pull && docker compose up -d'
```

If you changed `compose.vm.yml` or `.env`, copy them to the VM again first (the `scp` commands above).

## Troubleshooting

| Problem                                                | Cause and fix                                                                                                                 |
|--------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------|
| `AuthorizationPermissionMismatch` (403)                | The role is missing or hasn't applied yet. Wait a few minutes. Check: `az role assignment list --scope $STORAGE_ID --output table` |
| `KeyBasedAuthenticationNotPermitted`                   | Something used a key or connection string. In the CLI, add `--auth-mode login`. In the app, use the endpoint, not a connection string. |
| `DefaultAzureCredential failed to retrieve a token`    | No login found. On your machine: run `az login`. On the VM: check 4d.                                                          |
| The *Docker image* run fails with `denied` or `403`    | The package already exists and this repository may not write to it: the package → *Package settings* → *Manage Actions access* → add the repository with the *Write* role. |
| The *Docker image* run fails in the *test* job         | A test failed: open the run to see which one. No image was built, so the VM keeps running the previous one.                      |
| `denied` or `unauthorized` on `docker compose pull`     | The image is private: make it public (4f), or log in on the VM. Also check `APP_IMAGE` in `.env`.                               |
| `repository name must be lowercase`                    | Write the image name in `APP_IMAGE` in `.env` in lowercase (4g).                                                                 |
| `required variable … is missing a value`               | `.env` isn't next to `compose.yml` on the VM, or a value in it is missing: see 4g.                                               |
| `Could not resolve placeholder 'AZURE_STORAGE_ENDPOINT'` | No `.env` with `AZURE_STORAGE_ENDPOINT` in the folder the app starts in, and no environment variable either (step 3).        |
| `Access denied for user 'ek'` (MySQL) on the VM         | The passwords in `.env` changed after MySQL's first start; MySQL kept the old ones. Change them back, or start over with an empty database: `ssh $VM_USER@$VM_IP 'docker compose down -v && docker compose up -d'` (deletes the database). |
| The images end up in `uploads/`, not in Azure           | The `azure` profile isn't active. On your machine: see step 3. On the VM: `SPRING_PROFILES_ACTIVE: azure` in `compose.vm.yml` (4g). |
| `Communications link failure` (MySQL) inside Docker    | The app looks for MySQL on `localhost`. In Docker, use the service name: `jdbc:mysql://db:3306/…` (see 4g).                     |
| Can't open the app in the browser                      | Port 80 isn't open (4c), or the app isn't running: `ssh $VM_USER@$VM_IP 'docker compose logs app'`.                            |

## Stop or remove everything

The VM costs money while it runs.

```bash
az vm deallocate --resource-group $VM_RESOURCE_GROUP --name $VM_NAME   # Stop it (its disk still costs a little)
az vm start --resource-group $VM_RESOURCE_GROUP --name $VM_NAME        # Start it again (the IP may change)
```

To delete **everything** in the resource group, including the storage account and all uploaded images:

```bash
az group delete --name $RESOURCE_GROUP
```
