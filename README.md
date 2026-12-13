# Meshline

Meshline is a small event-mesh control plane. It is the kind of system an operations team uses when brokers, not request logs, are the product: place a broker on a cloud or a Kubernetes cluster, give it durable queues, publish on topics, and keep a consumer failure from disappearing.

Northline Payments, the sample tenant, runs card authorization and settlement out of Ottawa. The sample mesh is loaded on startup. Nothing here calls AWS, Azure, or GCP. The cloud agent writes the placement record those calls would produce, including a Kubernetes Deployment manifest, and the tests lock the delivery rules.

This project is not affiliated with any event-broker vendor.

## What is in the box

- `broker-core` is a Java library for topic filters, fan-out, and guaranteed delivery. A queue is not a topic. `*` matches one level, `>` matches the rest and must be last, and `>` consumes at least one level. Ack settles once. Nack requeues until `maxDeliveries`, then the message is dead-lettered. A consumer that never settles loses its lock and that counts as a failure. Publishes are idempotent on message id.
- `home-cloud` is a Spring Boot service. `POST /api/v1/brokers` returns `202` and an operation. The cloud agent walks that operation from accepted, to allocating, to configuring, to ready. Creates that can be retried require `Idempotency-Key`; the same key and body replay the original response, and the same key with a different body is `409`. Lists use a cursor in `pageToken`, not an offset. Errors are `application/problem+json`. `/api/v1` is the only supported version. Repair requires `If-Match`.
- `web` is the operations console: mesh health, provisioning progress, a publish and settle bench, dead letters, and incidents. It proxies to home-cloud when `MESHLINE_API_URL` is set. Without that variable it runs an in-process engine with the same HTTP contract, so the console still works where only Node is available. The Java tests are the semantics this repository stands behind.

## Run the control plane and the console

Java 21 and Node 22.

```bash
./gradlew :home-cloud:bootRun
```

Home cloud listens on port 7410. In another shell:

```bash
cd web
MESHLINE_API_URL=http://127.0.0.1:7410 npm install
MESHLINE_API_URL=http://127.0.0.1:7410 npm run dev
```

Open the console on port 7411. The footer reads `home-cloud` when the proxy is pointed at Java, and `embedded-console` when it is not.

```bash
./gradlew test
python3 tools/mesh.py brokers
```

`tools/mesh.py watch --operation <id>` polls a long-running operation until it succeeds or fails.

## Try the sample

`payments-prod` comes up with three brokers.

- `auth-ca-central` is running in `ca-central-1` with two authorization messages waiting on `auth.decision`.
- `settle-gcp` is degraded. Two settlement instructions are on the dead-letter list, and an incident is open. Acknowledge the incident before Repair will accept.
- `ledger-k8s` is placed onto `ottawa-eks` by the agent after startup. Its placement document is a Deployment manifest.

Publish `payments/cards/auth` and it reaches `auth.decision`. Publish `payments/settlement/post` and it reaches `settlement.inbound`. A topic with no subscriber is still remembered: a retry of that message id does not fan out again, even if a matching queue is added later.

Receive, then Ack or Nack. The third nack on `settlement.inbound` dead-letters the message and opens the incident if one is not already open.

Provision a broker from the console. Leave the dialog open. The bar moves as the agent ticks. Sending the form again reuses the idempotency key.

## API sketch

| Method | Path | Notes |
| --- | --- | --- |
| GET | `/api/v1/meshes` | `pageSize`, `pageToken` |
| POST | `/api/v1/meshes` | `Idempotency-Key`, `201` |
| GET | `/api/v1/brokers` | optional `meshId` |
| POST | `/api/v1/brokers` | `202`, `Location` points at the operation |
| GET | `/api/v1/brokers/{id}` | `ETag` |
| POST | `/api/v1/brokers/{id}/queues` | name, filter, maxDeliveries |
| POST | `/api/v1/brokers/{id}/messages` | topic and payload |
| POST | `/api/v1/brokers/{id}/queues/{name}/receive` | `204` when empty |
| POST | `/api/v1/brokers/{id}/queues/{name}/settle` | `ack` or `nack` |
| POST | `/api/v1/brokers/{id}/drain` | then delete is allowed |
| POST | `/api/v1/brokers/{id}/repair` | `If-Match`, no open incident |
| GET | `/api/v1/operations/{id}` | poll until `SUCCEEDED` or `FAILED` |
| POST | `/api/v1/incidents/{id}/acknowledge` | `If-Match` |

`GET /health` and `GET /ready` are the probes used by the Helm chart.

## Deploy shape

`Dockerfile` builds the home-cloud jar. `deploy/helm/meshline` runs two replicas, with readiness on `/ready` and liveness on `/health`. The chart does not provision a database. Home cloud uses in-memory H2 so a restart reloads the sample mesh. A production cut would point `spring.datasource` at Postgres and keep the same schema; guaranteed messages would stay in the broker, which is what `DurableQueue` is.

The placement adapters for aws, azure, gcp, and kubernetes validate the region and record the resource id. They do not hold cloud credentials.

## Tests that are supposed to hurt

`DurableQueueTest` covers a double ack, redelivery into the dead-letter list, a lock expiry, and two threads settling one receipt. `EventBrokerTest` checks fan-out, a null payload that must not be recorded as published, and eight publishers against four consumers with no lost or double-acked messages. `BrokerApiTest` covers idempotent create, a conflicting retry, the agent bringing a broker online, drain rejecting a later publish, pagination without skips or repeats, an unknown API version, and a region that is rejected before an operation exists.
