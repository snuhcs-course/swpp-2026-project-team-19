# Deployment (AWS)

How the backend runs for the demo: one EC2 instance serving the API over HTTPS, PostgreSQL on RDS, and menu photos in S3. Region: Seoul (`ap-northeast-2`).

```text
[Android app] --HTTPS--> [EC2: Caddy :443 -> uvicorn 127.0.0.1:8000 (systemd)]
                              |-- instance role --> [S3: menu photos, private; presigned URLs]
                              |-- security group -> [RDS PostgreSQL, no public access]
```

| Resource | Name |
| --- | --- |
| Domain | `bottlemap.o-r.kr` (free domain from 내도메인.한국) |
| S3 bucket | `bottlemap-menu-photos` |
| IAM role (EC2 instance profile) | `bottlemap-ec2-role`, inline policy `bottlemap-s3-photos` |
| EC2 instance / security group | `bottlemap-api` / `bottlemap-ec2` |
| RDS instance / database / user | `bottlemap-db` / `bottlemap` / `bottlemap` |
| CloudWatch alarm / SNS topic | `bottlemap-api-system-check-recover` / `bottlemap-alerts` |
| Outside uptime check | UptimeRobot monitor `bottlemap-api ready` |

Files used on the server are in [`deploy/`](deploy/): the systemd service, the watchdog (`watchdog.sh` with its service and timer), the Caddyfile, `env.production.example`, and `deploy.sh`.

Never commit or paste secrets (the RDS password, `GEMINI_API_KEY`, `NTS_SERVICE_KEY`); they live only in `backend/.env` on the server. Supabase secrets (the secret or `service_role` key, the Google client secret) are not needed and do not go on the server at all: the backend only reads the public `SUPABASE_URL`. The deploy key for automatic deployment lives only in GitHub secrets.

## 1. AWS resources (console)

1. **Budget alert.** Billing and Cost Management → Budgets → cost budget, e.g. $20/month with e-mail alerts at 50/80/100%. Exclude credits in the advanced options, otherwise spending shows as zero while credits are used up.
2. **S3 bucket** `bottlemap-menu-photos`: general purpose, ACLs disabled, **block all public access**, versioning off, SSE-S3 encryption. No bucket policy or CORS is needed; the app opens photos through presigned URLs.
3. **IAM role** `bottlemap-ec2-role`: trusted entity AWS service → EC2, no managed policies. Add an inline policy `bottlemap-s3-photos`:

   ```json
   {
     "Version": "2012-10-17",
     "Statement": [
       {
         "Effect": "Allow",
         "Action": ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
         "Resource": "arn:aws:s3:::bottlemap-menu-photos/*"
       }
     ]
   }
   ```

4. **EC2** `bottlemap-api`:
   - Ubuntu Server 24.04 LTS, a free-tier eligible type (e.g. `t3.micro`), 20 GiB gp3. Keep the key pair `.pem` file safe.
   - New security group `bottlemap-ec2`: SSH (22) from **my IP** only, HTTP (80) and HTTPS (443) from anywhere. Port 80 is needed for the certificate. Automatic deployment later opens SSH to anywhere (section 5).
   - Advanced details → IAM instance profile: `bottlemap-ec2-role`.
5. **Elastic IP**: EC2 → Elastic IPs → allocate, then associate it with `bottlemap-api`.
6. **DNS**: at 내도메인.한국, set the A record of `bottlemap.o-r.kr` to the Elastic IP. Check with `nslookup bottlemap.o-r.kr` until it returns the IP.
7. **RDS** `bottlemap-db`: standard create, PostgreSQL (latest available), template **Free tier**, master user `bottlemap` with a self-managed password, `db.t4g.micro` or `db.t3.micro`, gp3 20 GiB with storage autoscaling off.
   - Connectivity: **Connect to an EC2 compute resource** → `bottlemap-api`. This sets up the security groups and keeps public access off.
   - Additional configuration → **Initial database name: `bottlemap`**.
   - Creation takes about 10–15 minutes. Note the endpoint (Connectivity & security tab).
8. **Recovery alarm** (I5-P56). AWS moves the instance to other hardware when the host fails, keeping its Elastic IP and disk, and this alarm makes sure it does and tells us.
   - EC2 → Instances → `bottlemap-api` → Actions → Instance settings → Change auto-recovery behavior: **Default** (on).
   - Actions → Monitor and troubleshoot → Manage CloudWatch alarms → Create an alarm:
     - Alarm notification: on, SNS topic `bottlemap-alerts`.
     - Alarm action: on, **Recover**.
     - Group samples by **Maximum**, type of data **Status check failed: system** (not instance or any: recovery only helps with a host failure), `>= 1`, 2 consecutive periods of 1 minute. Name it `bottlemap-api-system-check-recover`. The console then shows the threshold as `>= 0.99`, which is the same, since the metric is 0 or 1.
   - SNS → Topics → `bottlemap-alerts` → Create subscription, protocol **Email**, one address each. A subscriber gets nothing until they confirm the "Subscription Confirmation" mail. Check it with Publish message on the topic.
   - Do not test it with `aws cloudwatch set-alarm-state`: that can run the recover action for real. A host failure cannot be caused on purpose, so the check is that the alarm shows **OK** and a published test message arrives.
   - The alarm is within CloudWatch's free 10 alarms. SNS cannot post to Discord itself (it sends its own JSON and a subscription confirmation that a Discord webhook cannot answer), so this alarm goes by e-mail only.

## 2. Server setup (SSH)

```sh
chmod 400 bottlemap-key.pem
ssh -i bottlemap-key.pem ubuntu@<elastic-ip>
```

**Swap and packages.** A small instance needs swap: `uv sync` runs out of memory without it, and so can the API when several menu imports run at once (1 GiB of memory). The server has 2 GiB of swap since 2026-11-30 (it had 1 GiB before; I5-P56). To resize an existing swap file, `sudo swapoff /swapfile && sudo rm /swapfile`, then the first line below with the new size; the `fstab` line stays as it is.

```sh
sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
sudo apt update && sudo apt install -y git curl caddy postgresql-client
curl -LsSf https://astral.sh/uv/install.sh | sh
source ~/.local/bin/env
```

**Code and settings.** Use `main`, or the branch being tested before it is merged (`git checkout <branch>`).

```sh
git clone https://github.com/snuhcs-course/swpp-2026-project-team-19.git
cd ~/swpp-2026-project-team-19/backend
cp deploy/env.production.example .env && chmod 600 .env
nano .env                 # POSTGRES_HOST (RDS endpoint), POSTGRES_PASSWORD, SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY, KAKAO_JAVASCRIPT_KEY
```

`.env` must stay plain `KEY=VALUE` lines: systemd reads it too and takes everything after `=` literally, comments included.

**Dependencies, database, seed data.**

```sh
uv sync --frozen --no-dev
uv run --no-sync --env-file .env alembic upgrade head
uv run --no-sync --env-file .env python scripts/seed_catalog.py
uv run --no-sync --env-file .env python scripts/seed_menu.py
```

If the connection fails, check the RDS endpoint and password, and that the RDS security group allows the EC2 one. To connect directly: `psql "host=<endpoint> user=bottlemap dbname=bottlemap sslmode=require"`.

**API service.**

```sh
sudo cp deploy/bottlemap-api.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now bottlemap-api
curl http://127.0.0.1:8000/health          # {"status":"ok","version":"<commit>"}
```

The server refuses to start when a setting is missing (e.g. `IMAGE_STORAGE=s3` without `S3_BUCKET`); `journalctl -u bottlemap-api -n 50` shows why.

systemd restarts the API 3 seconds after it stops for any reason (`Restart=always`), except after `systemctl stop`. After 10 failed starts within 5 minutes it gives up and the unit shows `failed` in `systemctl status bottlemap-api`; fix the cause, then `sudo systemctl reset-failed bottlemap-api && sudo systemctl restart bottlemap-api`.

`deploy.sh` does not install the unit file, so after `deploy/bottlemap-api.service` changes, run the `cp` and `daemon-reload` above again and `sudo systemctl restart bottlemap-api`. `systemctl cat bottlemap-api` shows the installed copy.

**Watchdog.** systemd restarts the process when it exits, but not one that runs without answering or cannot reach the database. A timer runs `deploy/watchdog.sh` every minute: it calls `/health/ready` (which runs a query on the database) with a 5-second limit, and after 3 failed checks in a row restarts the API, at most once every 10 minutes. It also restarts a unit that gave up after too many failed starts, and leaves a service stopped with `systemctl stop` alone.

```sh
sudo cp deploy/bottlemap-api-watchdog.service deploy/bottlemap-api-watchdog.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now bottlemap-api-watchdog.timer
systemctl list-timers bottlemap-api-watchdog.timer       # next run within a minute
journalctl -u bottlemap-api-watchdog -n 20               # checks that failed, and restarts
```

`deploy.sh` pulls the script with the code, so a change to `watchdog.sh` takes effect on the next deployment; a change to the two unit files needs the `cp` and `daemon-reload` again. The watchdog logs only failed checks (`readiness check failed (1/3)`) and restarts (`restarting bottlemap-api after 3 failed checks`, or `not restarting: last restart was ...` during the 10 minutes after one). During a database outage it restarts every 10 minutes, which does not fix the database and interrupts menu imports each time; to stop it while you work on the database, `sudo systemctl stop bottlemap-api-watchdog.timer`, and start it again afterwards.

To check it once installed: `sudo systemctl kill -s STOP bottlemap-api` freezes the process without ending it, so systemd sees it running. Within about 3 minutes the journal shows the restart and `/health/ready` answers again. (The frozen process is killed by the restart.) The check of 2026-11-30 is in [Recovery check](#recovery-check-i5-p56).

**Outside check** (I5-P56). Restarts and the watchdog run on the instance, so they cannot report the instance itself being down. UptimeRobot (free plan) checks `https://bottlemap.o-r.kr/health/ready` from outside every 5 minutes and alerts when it does not answer `2xx`, and again when it answers again:

- Monitor `bottlemap-api ready`, type HTTP(s), interval 5 minutes (the free plan's shortest), created 2026-11-30 03:10 KST.
- Alerts go by e-mail to the account's address (the backend owner; the free plan has no other e-mail contacts) and to the team's Discord channel through a webhook. The webhook URL lets anyone post to the channel, so it is kept only in UptimeRobot, never in the repository or a chat.
- The same integration also warns before the TLS certificate or the `o-r.kr` domain expires.
- With a 5-minute interval, an outage shorter than about 5 minutes (a restart, or the watchdog's 3 minutes) may not be reported, and an alert comes up to about 5 minutes late.

**HTTPS.**

```sh
sudo cp deploy/Caddyfile /etc/caddy/Caddyfile
sudo systemctl reload caddy
journalctl -u caddy -f                     # wait for "certificate obtained successfully"
```

## 3. Check

From your PC, with `BASE=https://bottlemap.o-r.kr`:

- `curl $BASE/health` returns `{"status":"ok","version":"<commit>"}`, and `$BASE/docs` opens Swagger UI.
- `curl -i $BASE/api/me -H "Authorization: Bearer not-a-jwt"` returns `401 UNAUTHENTICATED` with `WWW-Authenticate: Bearer`.
- On the server, `curl -sS <SUPABASE_URL>/auth/v1/.well-known/jwks.json` lists at least one key with `"alg": "ES256"`. An empty list means the Supabase project still signs with the legacy HS256 secret.
- The full flow, as in the [README](README.md#menu-import-upload-review-publish):
  1. Get an operator's access token: sign in at `$BASE/admin/` with an operator's Google account and run `(await supabaseClient.auth.getSession()).data.session.access_token` in the browser console. `GET $BASE/api/bars` with it for a bar id.
  2. Upload a photo named `sample.jpg` to that bar, then poll `GET $BASE/api/menu-imports/<id>` until `ready_for_review`.
  3. `imageUrl` is an `https://bottlemap-menu-photos.s3.ap-northeast-2.amazonaws.com/...` presigned URL that opens, and `imageUrlExpiresAt` is about 15 minutes later. The object appears in the S3 console under `menus/<barId>/<menuImportId>/`.
  4. Submit `review-and-apply`; the new menu shows in `GET $BASE/api/bars/<barId>/menu` and customer search.
- `sudo reboot`, wait a minute, and check `/health` again: both services start by themselves.
- In the Android app, set the base URL to `https://bottlemap.o-r.kr`.

Afterwards, reset the demo data (next paragraph).

**Reset the demo data** after a rehearsal, so the demo starts from the freshly seeded state. On the server, while nobody is uploading:

```sh
cd ~/swpp-2026-project-team-19/backend
uv run --no-sync --env-file .env python scripts/reset_demo.py            # shows what would be deleted
uv run --no-sync --env-file .env python scripts/reset_demo.py --apply
```

It deletes every menu import with its photos in S3, every menu board, every bar photo with its files in S3, and the bars, brands, products, and aliases added after seeding, then seeds the catalog and the Seorosang menu again. The first line of its output names the database, so check that it is RDS.

### Recovery check (I5-P56)

Done on the production server on 2026-11-30 between 03:47 and 04:02 KST (18:47 to 19:02 UTC on 11-29), with no menu import in progress (none `uploaded` or `processing` before, and no `Recovering` line after). One SSH window recorded `/health/ready` on `127.0.0.1` every second (`curl -m 2`; `000` means no answer), another followed `journalctl -u bottlemap-api -u bottlemap-api-watchdog -f`. Times below are KST.

| Test | Command | No answer | Recovered by | Outside alert |
|---|---|---|---|---|
| Process killed | `sudo kill -9 <MainPID>` at 03:47:06 | 03:47:06 to 03:47:11, about 6 s | systemd: `Main process exited, code=killed, status=9/KILL`, restart scheduled 3 s later (`restart counter is at 1`), started 03:47:10 | none (shorter than the 5-minute check) |
| Process frozen | `sudo kill -STOP <MainPID>` at about 03:48:45 | 03:48:45 to 03:51:11, about 2 min 27 s | watchdog: `readiness check failed` (1/3) 03:49:03, (2/3) 03:50:06, (3/3) 03:51:08, then `restarting bottlemap-api after 3 failed checks`; stopped and started again at 03:51:09 | none (shorter than the 5-minute check) |
| Service down | `sudo systemctl stop bottlemap-api` at 03:51:43, `start` at 03:57:56 | 03:51:43 to 03:57:58, about 6 min 15 s | a person (`systemctl start`); the watchdog leaves a stopped service alone, as intended | UptimeRobot "down" at 03:57 and "up" at 04:02, both by e-mail and on Discord |

- Every case came back without a person except the deliberate stop, and the frozen process was caught within the watchdog's 3 checks (2 min 27 s here, up to about 3 min).
- The outside check reports an outage about 5 minutes after it starts and its end up to about 5 minutes after it ends. Outages that end within 5 minutes may go unreported.
- `systemctl show -p NRestarts bottlemap-api` was `0` at the end: the manual `stop` and `start` reset the count, so the journal is the record of the automatic restart.
- Recovery alarm, set up on 2026-11-30: auto-recovery behavior is **Default**, the alarm has both actions (Recover and the SNS topic `bottlemap-alerts`) and was **OK** at 03:39, the e-mail subscription (backend owner) is confirmed, and a test message published to the topic arrived.
- Not tested: a host failure (the recovery alarm cannot be triggered on purpose) and a database restore (see [Rollback](#rollback)).

## 4. Redeploy

Pushes to `main` are deployed automatically once section 5 is set up. To deploy by hand (another branch, or before that setup), run on the server:

```sh
~/swpp-2026-project-team-19/backend/deploy/deploy.sh          # current branch
~/swpp-2026-project-team-19/backend/deploy/deploy.sh main     # switch branch first
```

It pulls, runs `uv sync --frozen --no-dev` and the migrations, restarts the service, and waits up to 60 seconds for `/health/ready` (each check limited to 5 seconds).

**Rollback.** If `uv sync`, the migrations, the restart, or the readiness check fails, `deploy.sh`:

1. Prints the last 50 service log lines.
2. Goes back to what was running. On the same branch, it moves the branch back to the previous commit (`git reset --keep`, which leaves local changes alone). If another branch was checked out (a branch deployed by hand), it checks that branch out again and leaves the deployed branch at origin's commit.
3. Runs `uv sync` again, restarts, and checks `/health/ready` once more.

It exits with an error either way, so the deploy job fails. The next deployment fast-forwards from there as usual. Each restart runs `systemctl reset-failed` first: code that dies at start-up is restarted every 3 seconds and soon hits the start limit, and systemd would then refuse the rollback's restart too.

- `rolled back and ready`: the previous commit runs. Fix the problem on `main` (or `git revert` the commit) and push.
- `the previous commit is not ready either`: the cause is probably outside the code, most often the database (`journalctl -u bottlemap-api`, the RDS console).
- `systemctl refused to start the previous commit`: systemd refused the start even after `reset-failed`; `systemctl status bottlemap-api` and the logs above say why.
- `no new commit to roll back from`: the pull brought nothing new, so there was nothing to undo; the same causes apply.
- **Migrations are not rolled back.** A failed upgrade changes nothing (PostgreSQL runs it in one transaction), but when the upgrade succeeded and the API then failed, the database keeps the new schema and the previous code runs on it; the output then says `migrations are not rolled back: the database stays at <new>, <old> before`. That is fine for a migration that only adds; otherwise downgrade by hand with the failed commit's migrations, after reading their `downgrade()` (it may drop data). Use a separate worktree, so that the running service's directory keeps the previous code:

  ```sh
  cd ~/swpp-2026-project-team-19/backend
  git worktree add /tmp/failed-deploy <failed commit>
  (cd /tmp/failed-deploy/backend && uv sync --frozen --no-dev && uv run --env-file ~/swpp-2026-project-team-19/backend/.env alembic downgrade <old>)
  git worktree remove --force /tmp/failed-deploy
  ```

`deploy.sh` and the watchdog share a lock (`backend/.deploy.lock`, created by the first deployment that runs this version of the script). The watchdog skips its check while a deployment holds it, and a deployment waits up to 10 minutes for the watchdog's run or another deployment to finish, then gives up with `another deployment has held ...`.

## 5. Automatic deployment (GitHub Actions)

When a push to `main` changes the backend, the **Backend CI/CD** workflow (`.github/workflows/backend-ci-cd.yml`) runs the tests. If they pass, its `deploy` job connects over SSH, runs `deploy.sh main`, and checks from outside that `https://bottlemap.o-r.kr/health` reports the commit it deployed (`version`). Pull requests only run the tests. A deployment can also be started from the Actions tab (Backend CI/CD → Run workflow on `main`); it runs the tests first as well.

Deployments run one at a time, and a running one is never cancelled. Each deploys the latest `main`. The jobs that change the server (this deploy, the seed, and the owner web upload) share the `deploy-production` concurrency group with `queue: max`: pending jobs wait in order instead of a newer one replacing the pending one.

### One-time setup

1. **Deploy key.** On your PC, create a key used only by GitHub Actions, without a passphrase:

   ```sh
   ssh-keygen -t ed25519 -N "" -C bottlemap-deploy -f bottlemap-deploy
   ```

   This writes `bottlemap-deploy` (private) and `bottlemap-deploy.pub` (public).

2. **Allow the key on the server, for `deploy.sh` only.** Add the public key to `~/.ssh/authorized_keys` with options in front:

   ```sh
   printf 'restrict,command="/home/ubuntu/swpp-2026-project-team-19/backend/deploy/deploy.sh main" %s\n' \
     "$(cat bottlemap-deploy.pub)" | ssh -i bottlemap-key.pem ubuntu@bottlemap.o-r.kr 'cat >> ~/.ssh/authorized_keys'
   ```

   - `command=` makes every connection with this key run `deploy.sh main`, whatever command the client sends.
   - `restrict` turns off terminals and port forwarding.
   - A leaked deploy key can therefore only redeploy `main`.
   - Check it: `ssh -i bottlemap-deploy ubuntu@bottlemap.o-r.kr ls` runs a deployment instead of `ls`.

3. **Host key.** Get the server's host key line, and check that its fingerprint matches the one the server reports over your usual SSH session:

   ```sh
   ssh-keyscan -t ed25519 bottlemap.o-r.kr                             # the line for the secret
   ssh-keyscan -t ed25519 bottlemap.o-r.kr | ssh-keygen -lf -          # its fingerprint
   ssh -i bottlemap-key.pem ubuntu@bottlemap.o-r.kr 'ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub'
   ```

   The workflow refuses to connect when the server answers with any other key. A new EC2 instance has a new host key, so update the secret then.

4. **GitHub secrets.** Settings → Environments → New environment `production` → Environment secrets:

   | Secret | Value |
   | --- | --- |
   | `DEPLOY_SSH_KEY` | The whole private key file `bottlemap-deploy`, including the `BEGIN` and `END` lines |
   | `DEPLOY_KNOWN_HOSTS` | The `bottlemap.o-r.kr ssh-ed25519 AAAA...` line from step 3 |

   Only jobs that declare the `production` environment can read them: the `deploy` job here, the `seed` job of the Seed catalog workflow ([Loading the catalog seed](#loading-the-catalog-seed)), and the `deploy` job of the Owner web CI/CD workflow ([Owner web](#owner-web-owner)). After saving, delete the local private key; GitHub is the only place that needs it.

5. **Security group.** GitHub-hosted runners connect from changing addresses, so `bottlemap-ec2` must allow SSH (22) from anywhere (`0.0.0.0/0`). Password login is off on Ubuntu EC2 images, so only the keys in `authorized_keys` can log in: your own key, the deploy key, which can only run `deploy.sh`, the seed key of the Seed catalog workflow, which can only run `deploy/seed.sh`, and the owner web upload key, which can only run `deploy/owner-web-upload.sh` ([Owner web](#owner-web-owner)).

### When a deployment fails

- Open the failed run → `deploy` → **Run deploy.sh on the server**. It shows the output of `deploy.sh`, including the last 50 service log lines and the result of the automatic rollback ([Rollback](#4-redeploy)) when a step fails or `/health/ready` does not answer.
- `deploy.sh` has already put back the previous commit on the server, but `main` still has the failed one, and the next push deploys it again. Revert it on `main` (`git revert <commit>`) and push, or push a fix. The revert is tested and deployed like any other change.
- To pause automatic deployment, remove the deploy key line from `authorized_keys`. Deploy jobs then fail at SSH; the tests still run.

### Owner web (`/owner/`)

The owner web (`owner-web/`, a React build) is not built on the server: the instance has 1 GiB of memory, and the build would compete with the API for it. The **Owner web CI/CD** workflow (`.github/workflows/owner-web-ci-cd.yml`) builds and tests it on every pull request that changes it. On a push to `main` that changes `owner-web/`, its `deploy` job uploads that tested build over SSH with a separate upload key. On the server, `deploy/owner-web-upload.sh` unpacks it into a new directory `~/bottlemap-owner-web/releases/<commit>-<time>-<pid>` (a new one even when the same commit is uploaded again) and switches the symlink `~/bottlemap-owner-web/current` to it in one step. The API serves `OWNER_WEB_DIR` (that symlink) at `/owner/` and looks it up on every request, so no restart is needed. It runs in the `deploy-production` queue, one at a time with the backend deployment and the seed.

- Every upload first waits until `/health` reports a commit that includes the last backend change up to the page's commit: the last commit touching the paths Backend CI/CD deploys. A newer commit also counts, since `deploy.sh` deploys the latest `main`. The page never calls an older API than the one it was built against, even when a web-only commit is merged right after a backend commit. When the server already has that change, the wait passes at once. If that backend deployment fails, the upload fails after about 40 minutes instead of serving a page the server cannot answer.
- Queued uploads run in the order they started waiting, so an older build can get its turn after a newer one. The upload is skipped when a newer `main` commit has changed `owner-web/` since; that commit's run uploads its own build. A newer commit that left `owner-web/` alone does not upload, so the older run still does.
- `deploy.sh` does not touch the owner web, and the owner web upload does not restart the API.
- Until the first upload, `https://bottlemap.o-r.kr/owner/` answers `503` with a short notice, and the API works as usual.
- To upload the current `main` again (after a failed upload, or once the setup below is done): Actions → **Owner web CI/CD** → Run workflow on `main`.

One-time setup. Steps 1 to 4 can be done before the workflow first runs on `main`: the upload script reaches the server with that commit's backend deployment, which the upload waits for.

1. **Upload key.** On your PC, create a key used only for the upload, without a passphrase:

   ```sh
   ssh-keygen -t ed25519 -N "" -C bottlemap-owner-web-upload -f bottlemap-owner-web-upload
   ```

2. **Allow the key on the server, for the upload script only:**

   ```sh
   printf 'restrict,command="/home/ubuntu/swpp-2026-project-team-19/backend/deploy/owner-web-upload.sh" %s\n' \
     "$(cat bottlemap-owner-web-upload.pub)" | ssh -i bottlemap-key.pem ubuntu@bottlemap.o-r.kr 'cat >> ~/.ssh/authorized_keys'
   ```

   The script takes only a full commit SHA as its command and a gzip tar of the build on stdin. It refuses an archive over 50 MB or that unpacks to over 200 MB or takes over 60 seconds to unpack, one without `index.html`, and anything but plain files and directories inside the build. It keeps the last three releases. It copies the hashed files (`assets/`) of the build being replaced, from the last 7 days, into the new one, so a page opened before the switch still loads its scripts after it.

3. **GitHub secret.** In the `production` environment, add `OWNER_WEB_UPLOAD_SSH_KEY`: the whole private key file `bottlemap-owner-web-upload`. The job reuses `DEPLOY_KNOWN_HOSTS`. Then delete the local private key.

4. **Settings.** Add `OWNER_WEB_DIR=/home/ubuntu/bottlemap-owner-web/current` to `backend/.env` and restart once (`sudo systemctl restart bottlemap-api`).

5. **Check.** Run the workflow on `main` (Run workflow). Its last step compares `https://bottlemap.o-r.kr/owner/` with the build it uploaded.

A leaked upload key can put any page at `/owner/`, on the same origin as `/admin` and the API, so it is more powerful than the deploy key. Keep it only in the `production` environment, and remove its `authorized_keys` line if it may have leaked. To roll back by hand: `ls -t ~/bottlemap-owner-web/releases` on the server, then `ln -sfn releases/<older directory> ~/bottlemap-owner-web/current` (no restart).

### Loading the catalog seed

Deployment does not touch the database contents. After a catalog change (`ai/catalog/`) is merged and deployed, load it with the **Seed catalog** workflow (`.github/workflows/seed-catalog.yml`), so anyone with write access to the repository can do it without SSH:

1. Check that the deployment of that `main` commit has finished (Actions → Backend CI/CD).
2. Actions → **Seed catalog** → Run workflow on `main` with mode **dry-run**. The log shows, per table, how many rows would be inserted and updated, then rolls back. A brand name that another brand already has under a different id fails here, without changes.
3. If the counts look right, run it again with mode **apply**.

The workflow refuses to run when the server is not running the `main` commit it was started from, and waits while a deployment is running. On the server it runs `deploy/seed.sh`, which runs `scripts/seed_catalog.py` with the deployed code and `.env`; the seed is one transaction, so a failed apply changes nothing. To run it by hand on the server: `~/swpp-2026-project-team-19/backend/deploy/seed.sh dry-run` (or `apply`).

The seed upserts by id: rows in the seed overwrite changes made to the same rows on the server, and rows removed from the seed are not deleted (see `scripts/seed_catalog.py`).

**Demo menu boards.** The modes `demo-menus-dry-run` and `demo-menus-apply` of the same workflow load only `ai/catalog/menu_seed_*_demo_v1.json` with `scripts/seed_menu.py` (one transaction per file). Each file replaces that bar's current menu board, so run them only when that is intended; `dry-run`/`apply` never touch menu boards. The demo files are built from human-reviewed labels (`ai/catalog/build_menu_seeds_demo.py`), not from the AI pipeline.


## 6. Operations

- **Logs:** `journalctl -u bottlemap-api -f` (API), `journalctl -u caddy -f` (HTTPS, proxy).
- **Request timing (I5-P39):** every request logs one line, such as `request method=GET path=/api/bars/{barId} status=200 ms=42` (`app/core/request_log.py`).
  - `path` is the route's template, `<unmatched>` when no route matched, and `/admin/{path}` for the dashboard's files. The query, the body and the headers are never logged; uvicorn's access line in the same log still has the query without the location (`app/core/access_log.py`).
  - `status` is `500` for a request that ended in an exception before its response was complete. `ms` runs from the request reaching the API to the last byte of its response: Caddy's time is not in it, and neither is the menu photo extraction that an upload starts after answering `202`.
  - The lines have a logger of their own (`bottlemap.request`, INFO), so they are in the service log although it shows only WARNING and above from the rest of the app.

  ```bash
  journalctl -u bottlemap-api --since "1 hour ago" | grep " request method="         # the lines
  journalctl -u bottlemap-api --since today | grep -E " request method=.* status=5"  # 5xx only
  cd ~/swpp-2026-project-team-19/backend
  journalctl -u bottlemap-api -o short-iso --since "24 hours ago" | python3 scripts/request_stats.py
  ```

  `scripts/request_stats.py` only reads (stdin, or files given as arguments) and needs only the standard library. It prints, for each method and route, the count, p50, p95 and p99 in ms and the 5xx count, then the 5xx count and share of all requests, the 10 minutes with the most requests, and the requests in each minute. Percentiles are the nearest rank. Use `-o short-iso` so that the minutes carry the date; with the default format they are printed without a year. To keep a copy for later, save the journalctl output to a file first and give the file to the script. journald drops the oldest lines when it reaches its size limit (`journalctl --disk-usage`).
- **Settings:** edit `backend/.env`, then `sudo systemctl restart bottlemap-api`.
- **Restarts during menu processing:** menu photo processing runs inside the API process, so a restart (a deployment included) stops it. At start-up the service resumes the unfinished imports and logs `Recovering N menu imports interrupted by a restart`; an import resumed 3 times fails instead and logs `failed after 3 recoveries` (`journalctl -u bottlemap-api | grep -i "recover"`). The owner then uploads the photos again. Keep a single API process (no `--workers`): the recovery assumes nothing else is processing at start-up.
- **Catalog changes:** load them with the Seed catalog workflow ([Loading the catalog seed](#loading-the-catalog-seed)).
- **Real extraction:** set `MENU_EXTRACTOR=gemini` and `GEMINI_API_KEY` (a paid-tier key, so uploaded menu photos are not used for training) and restart. The settings are checked at start-up.
- **Extraction through OpenRouter (I5-P19):** `MENU_EXTRACTOR=openrouter` reads each photo with CLOVA OCR and then the first route that answers:

  | Stage | Route | Taken when |
  |---|---|---|
  | 0 | OpenRouter, `OPENROUTER_EXTRACTION_MODEL` (`google/gemini-3.8-flash`) | always tried first |
  | 1 | OpenRouter, a model of `OPENROUTER_FALLBACK_MODELS` (`anthropic/claude-sonnet-5.5`) | every provider of the stage 0 model failed (OpenRouter moves on by itself) |
  | 2 | Gemini API, `EXTRACTION_DIRECT_MODEL` (**off**: empty in the template) | the OpenRouter call failed after its retries, answered 402 (out of credits), OpenRouter is paused, or today's paid photos are used up (`OPENROUTER_DAILY_PHOTO_LIMIT`) |
  | 3 | Gemini API, `EXTRACTION_MODEL` (`gemini-3.5-flash-lite`) | the stage 2 call failed (for example 429, the free quota), or stage 2 is off |
  | 4 | none: the photo is marked failed, and the owner uploads it again or types the menu | every call failed |

  - **Settings:** in `.env`, set `MENU_EXTRACTOR=openrouter`, `OPENROUTER_API_KEY`, `OPENROUTER_EXTRACTION_MODEL`, `OPENROUTER_FALLBACK_MODELS`, `GEMINI_API_KEY`, `EXTRACTION_MODEL`, `EXTRACTION_THINKING_LEVEL`, `CLOVA_OCR_INVOKE_URL` and `CLOVA_OCR_SECRET` (`deploy/env.production.example` has the adopted values), then `sudo systemctl restart bottlemap-api`. A missing or invalid setting stops the start and is named in `journalctl -u bottlemap-api` (`MENU_EXTRACTOR=openrouter is not configured: ...`).
  - **Stage 2 is off:** `EXTRACTION_DIRECT_MODEL` is left empty, so a photo OpenRouter does not read goes straight to stage 3 and its `raw_output.route.skipped` has `{"stage": 2, "reason": "direct_disabled"}`. It is empty because on the free key, every direct call to gemini-3.8-flash we made on 2026-11-26/27 (13 of 13) answered 503 "high demand", and the free quota is 20 requests a day. To turn stage 2 on, set it (for example `gemini-3.8-flash`) and restart; it then works as the table says.
  - **The key:** there is one OpenRouter key, the one the course issued. No further key can be made and no spending limit can be set on it in the dashboard, so the server and the team's evaluation runs use the same key and the same credits. It lives only in `backend/.env` on the server (`chmod 600`); the deployment workflow does not send it.
  - **Spending:** because the key has no limit of its own, the server keeps the spending down itself. `OPENROUTER_DAILY_PHOTO_LIMIT` (default 300) is how many photos the whole server sends to OpenRouter in a day (KST); at about $0.03 a photo that is about $9 a day. After that, nothing is refused: the rest of the day's photos start at stage 2 (stage 3 while stage 2 is off). The log says `extraction route stage=0 skipped: daily_paid_limit`, and the photo's `raw_output.route.skipped` has the reason `daily_paid_limit`. This is separate from the per-user limit (`MENU_PHOTO_DAILY_LIMIT`), which refuses uploads.
    - The count is read from the stored extraction runs (`extraction_runs` rows that ended today with `raw_output.route.stage` 0 or 1), so a restart or a deployment keeps it. It is read once after a restart and once a day, then counted in memory.
    - There is no reset. To allow more photos today, raise `OPENROUTER_DAILY_PHOTO_LIMIT` in `.env` and restart; to stop spending at once, set it to `1` (the lowest value) or go back to `MENU_EXTRACTOR=gemini`.
    - If the count cannot be read (the database is unreachable), photos start at stage 2 (stage 3 while stage 2 is off) until it can, and the log says `Could not count today's photos read through OpenRouter`.
    - Evaluation runs with the same key are not counted: they are not extraction runs of the server.
    - When the credits do run out, OpenRouter answers 402 and photos go to stage 2, so the service keeps running.
  - **Credits left:** the key has a credit limit the course set (checked on 2026-11-26: $100 in all, not refilled) and an expiry date (2026-12-20). On the server:

    ```bash
    cd ~/swpp-2026-project-team-19/backend
    curl -s https://openrouter.ai/api/v1/key -H "Authorization: Bearer $(grep '^OPENROUTER_API_KEY=' .env | cut -d= -f2-)"       | python3 -m json.tool | grep -E '"(limit|limit_remaining|usage|usage_daily|expires_at)"'
    ```

    `limit_remaining` is what is left in USD, `usage_daily` what was spent today (UTC day; evaluation runs with the same key included). The command prints neither the key nor its label. `GET /api/v1/credits` does not work with this key (it needs a management key).
  - **Telling the server's calls from evaluation calls:** only by the request header `X-Title`, which the OpenRouter activity page shows: the server sends `bottlemap-menu-extraction`, the evaluation scripts `menu-extraction-eval`.
  - **Data collection:** the account's privacy settings cannot be seen or changed by the team. The only protection is in each request: `provider: {"data_collection": "deny"}`, which keeps the photo away from providers that may store inputs or train on them. The server always sends it.
  - **Which route read a photo:** `journalctl -u bottlemap-api | grep "extraction route stage="`. Each photo logs one line with the stage, model, provider, tokens, cost and latency. Stage 0 is logged at INFO and every other stage at WARNING; the service log shows WARNING and above, so photos read at stage 0 do not appear there (they are in `extraction_runs.raw_output`). Photos read by the lite model: `grep "extraction route stage=3"`. A failed OpenRouter call logs `extraction route stage=0 failed (...)`, and the third in a row adds `OpenRouter is paused for 600s`. The same is stored per photo in `extraction_runs.raw_output` (`route.stage`, `route.model`, `route.skipped`, `costUsd`, `latencyMs`, token counts). `extraction_runs.model_name` is written at upload and always holds the stage 0 model.
  - **Pause:** after 3 failed OpenRouter calls in a row, stages 0 and 1 are skipped for 10 minutes (`OPENROUTER_BREAKER_FAILURES`, `OPENROUTER_BREAKER_COOLDOWN_S`), then one call is tried again. The count is in the process's memory, so a restart clears it.
  - **Lines of a facing page:** a photo of an open menu book can show the edge of the next page. A whisky line without a price whose name lies wholly in the left or right 10% of the photo is dropped before the lines are stored (`EXTRACTION_EDGE_STRIP_PERMILLE`, default 100, `0` turns it off). Each photo logs `extraction edge guard dropped=N`, at WARNING when N > 0, so `journalctl -u bottlemap-api | grep "extraction edge guard"` lists the photos that lost lines; the lines themselves are in `extraction_runs.raw_output.droppedEdgeRows` (name, OCR name lines, box). The 10% comes from one photo; if an owner reports a missing line, look there first.
  - **Waiting time:** one call is given up after 330 s (`EXTRACTION_WALL_TIMEOUT_S`; the longest call measured was 181 s). A failing OpenRouter call is retried 5 times with waits of 5, 10, 20, 40 and 60 s before stage 2, so the first photos of an outage take minutes longer.
  - **How long an import takes (I5-P43):** the photos of one import are read one after another, so 15 photos take about 15 times one photo: about 7 minutes at the median (28 s a photo) and up to about 18 minutes if every photo is slow (71 s, the 95th percentile), plus about a second of OCR a photo and the matching at the end. Imports of different bars run at the same time, each in a thread of the API process, and do not wait for each other; they share the one extractor, so they also share the pause above. Each import in progress holds one of the process's worker threads (40 by default) until it ends.
  - **Free Gemini key:** stages 2 and 3 use `GEMINI_API_KEY`. With a free-tier key, Google may use the photos sent there to improve its services and the request cannot opt out; the privacy policy has to say so. Stages 2 and 3 also share that key's daily quota with the LLM matching layer.
  - **Back to the old extractor:** set `MENU_EXTRACTOR=gemini` and restart. Nothing else has to be removed: with `gemini` the OpenRouter settings are not read.
- **Daily menu photo limit (I5-A2):** each user may upload `MENU_PHOTO_DAILY_LIMIT` menu photos a day (default 30, reset at midnight KST); an upload that does not fit is refused with `429 RATE_LIMITED`. The count is in the process's memory, so a restart clears it. To let one owner upload more today, clear their count in the operator dashboard (`/admin/`, "요청 수 초기화", kind "메뉴 사진 등록") or with `POST /api/request-limits/reset`. To change the limit, edit `.env` and restart.
- **Business registration check (NTS):** `NTS_SERVICE_KEY` in `.env` (a data.go.kr key for 국세청_사업자등록정보 진위확인 및 상태조회 서비스). Restart after setting it (the service reads `.env` only when it starts). Without it, owner applications are accepted with the result `unavailable` and `POST /api/owner-applications/{applicationId}/verify-business` answers `503`; once it is set, an operator rechecks those applications with that API. A wrong or unregistered key looks the same as an NTS outage (`unavailable`, `503`), so after setting it, recheck one pending application and see that it answers `200`; otherwise `journalctl -u bottlemap-api | grep "NTS business check"` shows the reason (e.g. `HTTP 401` for a wrong key).
- **Google login (Supabase):** `SUPABASE_URL` in `.env`, then restart. If a real Google token gets `503`, check that `SUPABASE_URL` is set and look for `signing keys are unavailable` in `journalctl -u bottlemap-api`. A Free-plan Supabase project is paused after about a week without activity, and then every signed-in request gets `503`; check the project in the Supabase dashboard before a demo.
- **Operator dashboard (`/admin`):** the web page where operators review owner applications, served by the API itself at `$BASE/admin/`. It signs in with Google through Supabase in the browser, so it needs, once:
  1. `SUPABASE_PUBLISHABLE_KEY` in `.env` (Supabase dashboard > Project Settings > API Keys: the publishable key, or the legacy `anon` key). It is public by design and is sent to the browser; never put the secret or `service_role` key here. Without it the page cannot sign in.
  2. Supabase dashboard > Authentication > URL Configuration: add `https://bottlemap.o-r.kr/admin/` to Redirect URLs (and `http://localhost:8000/admin/` for local development).
  3. Google Cloud: the Web client used by Supabase lists `<SUPABASE_URL>/auth/v1/callback` under Authorized redirect URIs. The app's ID-token login does not use this redirect, so it may be missing.
  4. For the map and address search in new_bar approvals: `KAKAO_JAVASCRIPT_KEY` in `.env` (Kakao Developers > the team's app > App Keys: the JavaScript key, from the same app as the Android native app key). It is public by design and is sent to the browser, so it works only on the domains registered under Platform > Web: register `https://bottlemap.o-r.kr` (and `http://localhost:8000` for local development), and keep the Kakao Map service enabled for the app. Never put the REST API or Admin key here. Without it, or on an unregistered domain, the approval form says so and the operator types the coordinates. On an unregistered domain the map still loads but the address search fails with `401`; locally, open `http://localhost:8000/admin/`, not `127.0.0.1` (uvicorn prints the latter), because Kakao treats them as different domains.
  5. Restart after changing these keys (`sudo systemctl restart bottlemap-api`); the service reads `.env` only when it starts.
  6. Check: open `$BASE/admin/`, sign in with an operator's Google account, and see the pending list. Open a pending `new_bar` application and press 주소로 좌표 찾기: the coordinates fill in and the map shows a marker. A signed-in user who is not an operator sees an access message; the APIs themselves refuse them (`403`).
- **Operator notices on Discord (I5-A5):** the API posts to a Discord channel when `/admin` gets new work: a new owner application (a reapplication included), a new menu item check (spec 3.18), and an owner's new request to change the bar's name, address or location (spec 3.20). Each message has only the kind of work, the bar's name (new or existing bar for an application; for a change request its current name and which fields change, not the new values) and the `/admin/` link; never an e-mail, phone number, business number or photo. The notices of one request come in one message.
  - **Webhook:** in Discord, the channel's settings > Integrations > Webhooks > New Webhook, then Copy Webhook URL. It needs the Manage Webhooks permission on the channel.
  - **Setting:** `DISCORD_ADMIN_WEBHOOK_URL=<the URL>` in `backend/.env`, then `sudo systemctl restart bottlemap-api`. The service reads it only when it starts, and a value that is not an `https` URL stops the start.
  - **The URL is a secret:** anyone who has it can post to the channel. It lives only in `backend/.env` on the server: never in the repository, a chat, or a log. If it leaks, delete the webhook in Discord, make a new one, and set that.
  - **Turning it off:** empty the value (`DISCORD_ADMIN_WEBHOOK_URL=`) and restart. Nothing else changes.
  - **When it is sent:** after the request's database commit, in the background after the response, with a 3-second limit. A request that fails or is rolled back (a validation error, a duplicate application, a menu version conflict) sends nothing, and a failed send changes no answer. It only logs a warning without the URL: `journalctl -u bottlemap-api | grep "Admin notice was not sent"` (`HTTP 404` when the webhook was deleted, `timed out after 3 s`, or the kind of network error).
  - A notice can be lost (Discord down, or a restart before it is sent); the dashboard lists stay the source of truth.
- **Owner web (`/owner/`):** the bar management pages for owners without an Android phone, served by the API at `$BASE/owner/` from `OWNER_WEB_DIR` and uploaded by GitHub Actions ([Owner web](#owner-web-owner)). It uses the same `SUPABASE_PUBLISHABLE_KEY` and `KAKAO_JAVASCRIPT_KEY` as `/admin` (`/owner/config.js`). It signs in with Google through Supabase like `/admin`, with its own session: Supabase dashboard > Authentication > URL Configuration must list `https://bottlemap.o-r.kr/owner/` under Redirect URLs (and `http://localhost:5173/owner/` for `npm run dev`, `http://localhost:8000/owner/` for a local build). Without it, Supabase sends the owner back to the Site URL instead of the owner web after Google sign-in.
- **Privacy policy (`/privacy`):** a static page served by the API itself at `$BASE/privacy`, with no setting or sign-in. The app, the owner web and the store listing link to it. Its text is `backend/app/privacy/static/index.html`, so a change ships with the backend deployment; update the effective date and the change history in the page with it. Check: `curl -I $BASE/privacy` answers `200` with `Content-Security-Policy: default-src 'none'; style-src 'self'; ...`.
- **Temporary login** is off on the server since 2026-11-02 (`TEMP_AUTH_ENABLED=false`); everyone signs in with Google. Keep it off: while it is on, anyone who reaches the server gets an operator token. `curl -i -X POST $BASE/api/auth/temp-login` must return `404`, and the start log must not show `Temporary login is on` (`journalctl -u bottlemap-api | grep "Temporary login is on"`).
- **Known limitation:** an import that is `processing` when the service restarts stays there; delete it with `reset_menu_imports.py` and upload again.
- **Cost:** stop the EC2 and RDS instances when idle. A stopped RDS instance starts again by itself after 7 days, and the Elastic IP is billed while the instance is stopped.
- **Business number keys:** `BUSINESS_NUMBER_ENCRYPTION_KEYS` and `BUSINESS_NUMBER_HMAC_KEY` are required; see [Business number keys](#business-number-keys).

### Business number keys

The business registration numbers of owner applications are stored only encrypted (`app/core/business_number_crypto.py`). Two keys in `.env` protect them:

- `BUSINESS_NUMBER_ENCRYPTION_KEYS`: encrypts the numbers, which the server decrypts for the operator dashboard and the NTS recheck. A comma-separated list: the first key encrypts, every key decrypts.
- `BUSINESS_NUMBER_HMAC_KEY`: makes the lookup values that find equal numbers (pending duplicates, and numbers shared between applications). Not used for encryption, and it must differ from the encryption keys.

Each key is base64url of 32 random bytes:

```sh
uv run python -c "from cryptography.fernet import Fernet; print(Fernet.generate_key().decode())"
```

- **Start-up:** the service does not start without valid keys (`journalctl -u bottlemap-api` names the setting). The migration that encrypted the existing numbers (`bec46a7503af`) also needs them, so set them before deploying it.
- **Keep a copy:** store both keys in the team password manager as well as in `.env`. Never commit them or paste them into chat or logs.
- **Losing the encryption key:** the stored numbers cannot be recovered. The dashboard shows no number, and the NTS recheck fails for those applications; database backups and snapshots do not help, as they hold only the encrypted values. Duplicate checks keep working with the lookup key.
- **Losing the lookup key:** older applications are no longer found as duplicates. With the encryption key still there, generate a new lookup key and recompute the values (below).
- **Changing a key** (when a key may have leaked, or someone who had it leaves) uses `scripts/rotate_business_number_keys.py`. Without `--apply` it runs and rolls back, printing only the number of rows.
  - Encryption key, while the service runs: put the new key first in `BUSINESS_NUMBER_ENCRYPTION_KEYS` with the old one after it, restart, run `uv run --env-file .env python scripts/rotate_business_number_keys.py --apply`, then remove the old key and restart again.
  - Lookup key, with the service stopped (a request in between would compare numbers under the wrong key): `sudo systemctl stop bottlemap-api`, type the new key without echoing it (`read -rs NEW_BUSINESS_NUMBER_HMAC_KEY && export NEW_BUSINESS_NUMBER_HMAC_KEY`), run `uv run --env-file .env python scripts/rotate_business_number_keys.py --hmac --apply`, put the new key in `BUSINESS_NUMBER_HMAC_KEY`, `unset NEW_BUSINESS_NUMBER_HMAC_KEY`, and `sudo systemctl start bottlemap-api`. The script reads the new key from that environment variable, not from an argument, so it stays out of the shell history and the process list.
  - Update the copy in the password manager after either change.

### Adding an operator

1. The person signs in with Google once, in the app or at `$BASE/admin/`, so `GET /api/me` creates their user.
2. Give them the operator role. Until the API has a way to manage roles, this is done only by the backend owner changing `users.user_type` in the database by hand; the new role applies from the user's next request.
3. Check: they reload `$BASE/admin/` and see the owner application list.

`.env` is read only when the service starts, so any change to it, `TEMP_AUTH_ENABLED` included, needs `sudo systemctl restart bottlemap-api`. The `local-dev-user` row left from the temporary-login period stays in `users` and does no harm.

## 7. Turning features off, rolling back, and halting

What the team can do when a feature misbehaves in production, without a new app build: turn it off with a server setting, roll the backend back, or stop a release. Server settings apply to the app and the owner web at once, so no remote-config SDK is needed.

### Kill switches

Each switch is a line in `backend/.env` on the server, followed by `sudo systemctl restart bottlemap-api`. A restart resumes interrupted menu imports ([Operations](#6-operations)), except with `MENU_EXTRACTOR=off`: the imports then stay `uploaded` or `processing` and resume at the first start with extraction on again, the owner can cancel them meanwhile, and the log says `Menu import is off (MENU_EXTRACTOR=off); not recovering N unfinished menu imports: <ids>`. `deploy/env.production.example` has the adopted values; read the current ones on the server with `grep -E '^(MENU_EXTRACTOR|OPENROUTER_DAILY_PHOTO_LIMIT|MATCHING_LLM_ENABLED|EMBEDDING_ENABLED|SEARCH_SIMILAR_ENABLED)=' ~/swpp-2026-project-team-19/backend/.env`, which prints no key.

| Feature | Setting | To turn it off | While it is off |
|---|---|---|---|
| LLM matching | `MATCHING_LLM_ENABLED` | `false` | Menu lines the rules leave unconfirmed get no LLM candidates; the owner links them in review or publishes them without a product. |
| Embedding candidates | `EMBEDDING_ENABLED` | `false` | Unmatched lines get no similar-product candidates. |
| Customer search "similar" | `SEARCH_SIMILAR_ENABLED` | `false` | A search that finds nothing answers `matchType: none` instead of similar products. |
| Paid extraction (OpenRouter) | `MENU_EXTRACTOR`, or `OPENROUTER_DAILY_PHOTO_LIMIT` | `gemini` to stop it at once; a lower limit only reduces it | With `MENU_EXTRACTOR=gemini`, photos skip OpenRouter and are read by the Gemini API ([Extraction through OpenRouter](#6-operations)). The lowest limit is `1` (`0` is refused), and it still lets one photo a day through OpenRouter when none has gone yet that day. This stops the spending, not the AI. |
| AI menu extraction | `MENU_EXTRACTOR` | `off` | No menu photo goes to an AI service. New menu photo uploads answer `503 MENU_IMPORT_DISABLED` and store nothing; owners enter menus by hand. |

**Turning AI menu extraction off.** Set `MENU_EXTRACTOR=off` and restart. Note the current value first (the `grep` above); turn extraction on again by putting that value back and restarting.

A restart does not stop an import that is being read: the old process waits for it to finish and keeps sending its remaining photos, for up to 90 seconds until systemd kills it. When no more photos may go out (a privacy or provider incident), stop the process at once instead: `sudo systemctl kill -s KILL bottlemap-api`. systemd starts it again with the new setting about 3 seconds later, and the interrupted import is left as described above.

While it is off:

- `POST /api/bars/{barId}/menu-imports` answers `503 MENU_IMPORT_DISABLED` after the usual sign-in, permission and bar checks. It stores no photo or import and does not count against the daily photo limit, and a retry of an upload accepted before gets the same answer.
- Approving an owner application creates the owner but not the first menu import, as when the bar already has an unfinished one. The menu photos stay with the application, and the owner enters the menu by hand or uploads the photos again once extraction is back on.
- Everything else works as before: reading, reviewing (`review-and-apply`) and canceling imports made before, manual entry (`POST /api/bars/{barId}/menu/items`) and publishing, and customer search. Manual entry uses neither extraction nor LLM matching.
- The Android app shows the server's message ("지금은 메뉴판 사진으로 메뉴를 등록할 수 없습니다. 메뉴를 직접 입력해 주세요."). The owner web does not know the code yet and shows its general server error ("서버에서 문제가 생겼어요. 잠시 후 다시 시도해 주세요."). Both are read from the code, not checked on a device.

Even with extraction on, nothing extracted is published by itself: every import waits for the owner's review, so a wrong extraction reaches customers only if the owner approves it. Spending is capped by `OPENROUTER_DAILY_PHOTO_LIMIT` and uploads per user by `MENU_PHOTO_DAILY_LIMIT`.

### Rollback

- **Backend:** a failed deployment rolls itself back ([Rollback](#4-redeploy)). To undo a deployment that passed its checks but is wrong, `git revert` the commit on `main` and push; that deploys like any other change. Migrations are not reverted with the code; downgrade them by hand as described there.
- **Database:** RDS automated backups are kept for **1 day** (backup window 19:40-20:10 UTC, checked on 2026-11-29), so the database can be restored to any point in the last 24 hours only; data loss found later cannot be undone this way. Before a risky migration or bulk change, take a manual snapshot (RDS console > `bottlemap-db` > Actions > Take snapshot), which is kept until it is deleted. A restore creates a new instance: set `POSTGRES_HOST` in `.env` to its endpoint (and any other `POSTGRES_*` value that changed) and restart. The backend builds its connection from these and reads no `DATABASE_URL`. A restore has not been practised yet (planned in I5-P56 and skipped). Use it only for data loss, as it loses every write after the restore point.
- **App:** a release cannot be taken back from phones. Ship a fix build with a higher `versionCode` (roll forward), and turn the feature off with a switch above until it is out.
- **Older app versions:** the server keeps answering every app version still in use. After Beta, API changes are backward compatible only: new fields may be added, but no path, field or error code that an older version uses is removed or changed.

### Halt rules

Decided before release, so nobody has to argue about them during an incident.

| Situation | What to do |
|---|---|
| Severity 1 defect (the release cannot be used) | Turn the feature off if a switch covers it; otherwise roll the backend back or ship a fix build. Stop the rollout until it is fixed. |
| Wrong menus published | Turn off LLM matching, and extraction (`MENU_EXTRACTOR=off`) if the wrong lines came from it. An operator removes the wrong items or sets the bar inactive (operator dashboard). Find out which lines were wrong before turning it on again. |
| Data loss or corruption | Stop deploying. Roll the backend back, and restore the database only if the data cannot be fixed in place. |
| AI cost or quota running out | If only the cost is the problem, lower `OPENROUTER_DAILY_PHOTO_LIMIT` first: photos over the limit go to the Gemini API. Even `1` lets one photo a day through OpenRouter, so to stop OpenRouter at once set `MENU_EXTRACTOR=gemini`. If the Gemini API quota is used up too, or AI has to stop at once, set `MENU_EXTRACTOR=off`. Owners can keep entering menus by hand. |
| Server down or not ready | Automatic: restart and watchdog ([Server setup](#2-server-setup-ssh)), and recovery to other hardware when the host fails (the recovery alarm). The outside check alerts the backend owner by e-mail and the team on Discord when it lasts about 5 minutes. If it stays down, check the database and the last deployment. |

The backend owner turns server switches on and off and rolls the backend back; the PM decides to halt or resume a release. Write each incident down with the time, what was turned off, and when it was turned on again.

## 8. Teardown

When the project ends: delete the RDS instance (and any snapshots), terminate the EC2 instance, release the Elastic IP, empty and delete the S3 bucket, delete the IAM role and the `bottlemap-*` security groups, remove the DNS record, delete the CloudWatch alarm `bottlemap-api-system-check-recover` and the SNS topic `bottlemap-alerts`, delete the UptimeRobot monitor and the Discord webhook, and delete the `production` environment (with its deploy, seed, and owner web upload keys) on GitHub.
