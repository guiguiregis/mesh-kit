# Meshline

Meshline is a small website and service for practicing how a company runs message servers.

A message server holds a short note until another program has finished with it. A shopper taps a card. One program writes "this card was approved for $18.20" and hands that sentence to the server. The ledger program later asks "what is next?", records it, and says "done." If the ledger crashes halfway, the sentence is still there for the next try.

Meshline does not take payments, charge cards, or move money. The sample on the page is a made-up Ottawa company, Northline Payments, so the notes already on the page look like card and settlement news. You can type other notes. Nothing in this project calls Amazon, Google, Azure, or a real computer cluster. It writes down the placement those calls would produce, including a Kubernetes sheet for a server that would run on a cluster.

This project is not a product of any message-server company.

## What you see

The page opens on Northline's production group of servers.

- **auth-ca-central** is ready, placed in Amazon's Canada region. Two notes are waiting on the list `auth.decision`: one approved card for $18.20, and one declined card for $64.00.
- **settle-gcp** is in trouble, placed in Google's Montreal region. Two "send the money" notes failed three times. They are set aside, an incident is open, and this server is marked degraded. The card server keeps working.
- **ledger-k8s** starts out still being set up. A few seconds later the app finishes placing it on a made-up cluster called `ottawa-eks`.

A second group, staging, is empty.

Restarting the app puts this sample back and drops anything you added during the session. The notes live in memory.

## The two boxes on a server page

**Topic** is the subject, a path of words separated by slashes. **Payload** is the message text.

These subjects land on a list:

- On the card server, `payments/cards/` plus one more word, such as `payments/cards/auth`. That list is `auth.decision`.
- On the settlement server, `payments/settlement/` plus one more word, such as `payments/settlement/post`. That list is `settlement.inbound`.

The text can be the JSON already filled in, or a plain sentence such as `card 44 was approved`. It must not be empty, and it must be 32KB or smaller.

`orders/shipped` is accepted and then has nowhere to go, because neither sample list is subscribed to it. A subject with a space, an empty piece (`payments//auth`), a `*`, or a `>` is rejected.

Take the next message, then mark it done or failed. Done removes it. Failed puts it back at the front. The third failure on the settlement list sets it aside, marks that server degraded, and opens an incident if one is not already open. A set-aside note can be put back on the list.

## What you need

- For the website only: Node.js 22.
- For the Java service and the automated tests: Java 21. The Gradle wrapper is already in the repo, so you do not install Gradle yourself.
- For the small command-line helper: Python 3, which is already on most machines.

Check with:

```bash
node -v
java -version
python3 --version
```

## Fastest way to try the website

From the repo folder:

```bash
cd web
npm install
npm run dev
```

Open http://127.0.0.1:7411.

The footer reads `embedded-console`. The page is doing the work itself. You can add a server, send a message, mark it done or failed, and mark the settlement incident handled. You do not need Java for this.

Stop it with Ctrl+C.

## Run the website against the Java service

Use two terminals. In the first, from the repo folder:

```bash
./gradlew :home-cloud:bootRun
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

Leave that terminal open. The Java service listens on port 7410. The first start downloads dependencies, so it takes longer than the next ones.

In the second terminal:

```bash
cd web
npm install
MESHLINE_API_URL=http://127.0.0.1:7410 npm run dev
```

On Windows PowerShell, set the variable for that command like this:

```powershell
$env:MESHLINE_API_URL = "http://127.0.0.1:7410"
npm run dev
```

Open http://127.0.0.1:7411. The footer reads `home-cloud`. The page is now talking to the Java service.

## What to click

1. Open the mesh page. Wait until **ledger-k8s** changes from "still being set up" to ready.
2. Open **auth-ca-central**. Take the next message. Mark it done. The other card message is still waiting.
3. Send a new one. Leave the subject as `payments/cards/auth` and change the text. Take it, then mark it failed. It returns to the list.
4. Open **settle-gcp**. The two failed notes are on the set-aside list. Put one back if you want to try it again.
5. Open the incident, write a note, and mark it handled.
6. Add a server from the mesh page. Pick a place, name it, and submit. Leave the dialog open. The bar moves through accepted, setting it up, configuring, and ready. Submit the same dialog again and it reuses the first request instead of creating a second server.

Drain means a server stops taking new messages. Delete is allowed after a drain, or after a setup that failed.

## Run the tests

The Java tests are the behavior this repo stands behind. They check that a message is delivered once, that a double "done" cannot succeed twice, that three failures set a message aside, and that creating the same server twice with the same key does not create two servers.

From the repo folder:

```bash
./gradlew test
```

On Windows:

```bat
gradlew.bat test
```

To build the website, which is what CI does for the console:

```bash
cd web
npm ci
npm run build
```

`npm run lint` in `web` runs the linter.

## Command-line helper

With the Java service already running:

```bash
python3 tools/mesh.py brokers
python3 tools/mesh.py publish --broker <id> --topic payments/cards/auth --payload '{"ok":true}'
python3 tools/mesh.py watch --operation <id>
```

`brokers` prints each server. `publish` sends one message. `watch` prints a setup job until it succeeds or fails. The id comes from the broker list or from the `Location` header when you create a server.

## Parts of the repo

- `broker-core` is the Java library that matches a subject to a list and holds messages until they are done, failed, or set aside.
- `home-cloud` is the Java service on port 7410. The website calls it when `MESHLINE_API_URL` is set.
- `web` is the website on port 7411. Without `MESHLINE_API_URL`, it does the same work in process.
- `tools/mesh.py` is the small Python helper.
- `Dockerfile` builds the Java service. `deploy/helm/meshline` is a Helm chart that runs it, with a readiness check on `/ready` and a liveness check on `/health`.

## API

The service only answers `/api/v1`. A wrong version is rejected. Errors come back as `application/problem+json`. Lists use `pageSize` and `pageToken`.

| What you are doing | Method and path |
| --- | --- |
| List groups of servers | `GET /api/v1/meshes` |
| Add a group | `POST /api/v1/meshes` |
| List servers | `GET /api/v1/brokers` |
| Add a server | `POST /api/v1/brokers` returns 202 and an operation to poll |
| Read one server | `GET /api/v1/brokers/{id}` |
| Add a list on a server | `POST /api/v1/brokers/{id}/queues` |
| Send a message | `POST /api/v1/brokers/{id}/messages` |
| Take the next message | `POST /api/v1/brokers/{id}/queues/{name}/receive` |
| Mark it done or failed | `POST /api/v1/brokers/{id}/queues/{name}/settle` with `ack` or `nack` |
| Stop new messages | `POST /api/v1/brokers/{id}/drain` |
| Repair a server | `POST /api/v1/brokers/{id}/repair` |
| Check a setup job | `GET /api/v1/operations/{id}` |
| Mark an incident handled | `POST /api/v1/incidents/{id}/acknowledge` |
| Health checks | `GET /health` and `GET /ready` |

Creating a server, a group, a drain, a delete, or a repair needs an `Idempotency-Key` header. The same key and the same body return the original answer. The same key with a different body is a conflict, and a second server is not created.

## Where the data lives

The Java service stores its rows in an in-memory database. The chart does not start a database. A restart loads the Northline sample again. Servers and messages you created in that session are gone.
