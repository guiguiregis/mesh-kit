/**
 * In-process control plane used when MESHLINE_API_URL is unset.
 * The Java home-cloud service is the implementation the tests lock down.
 * This engine keeps the same HTTP contract so the console still runs
 * where only Node is available.
 */

export type Result = {
  status: number
  body: unknown
  headers?: Record<string, string>
}

export class Problem extends Error {
  constructor(
    public status: number,
    public type: string,
    public title: string,
    detail: string,
  ) {
    super(detail)
  }
}

type Mesh = {
  id: string
  name: string
  description: string
  environment: string
  sequence: number
  createdAt: string
}

type Broker = {
  id: string
  meshId: string
  name: string
  provider: string
  region: string
  plan: string
  desiredState: string
  actualState: string
  statusMessage: string
  placementResourceId: string | null
  placementManifest: string | null
  version: number
  sequence: number
  createdAt: string
  updatedAt: string
}

type QueueDef = {
  brokerId: string
  name: string
  filter: string
  maxDeliveries: number
}

type Delivery = {
  brokerId: string
  queueName: string
  messageId: string
  topic: string
  payload: string
  deliveryCount: number
  receipt: string | null
  deadReason: string | null
  state: "pending" | "inflight" | "dead"
  lockedUntil: number
}

type Operation = {
  id: string
  brokerId: string
  kind: string
  status: string
  phase: string
  progress: number
  error: string | null
  sequence: number
  createdAt: string
  updatedAt: string
}

type Incident = {
  id: string
  brokerId: string
  queueName: string
  title: string
  detail: string
  impact: string
  version: number
  sequence: number
  openedAt: string
  acknowledgedAt: string | null
  acknowledgement: string | null
}

type StoredCall = { fingerprint: string; status: number; body: unknown; location?: string }

const REGIONS: Record<string, string[]> = {
  aws: ["ca-central-1", "us-east-1", "eu-west-1"],
  azure: ["canadaeast", "eastus", "westeurope"],
  gcp: ["northamerica-northeast1", "us-central1", "europe-west1"],
  kubernetes: ["ottawa-eks", "montreal-aks", "onprem-ocp"],
}

const NAME = /^[a-z][a-z0-9-]{2,40}$/
const QUEUE = /^[a-z][a-z0-9._-]{1,62}$/

function nowIso() {
  return new Date().toISOString()
}

function problem(status: number, type: string, title: string, detail: string): never {
  throw new Problem(status, type, title, detail)
}

function matches(filter: string, topic: string) {
  const pattern = filter.split("/")
  const actual = topic.split("/")
  function walk(pi: number, ai: number): boolean {
    if (pi === pattern.length) return ai === actual.length
    const token = pattern[pi]
    if (token === ">") return pi === pattern.length - 1 && ai < actual.length
    if (ai === actual.length) return false
    if (token === "*" || token === actual[ai]) return walk(pi + 1, ai + 1)
    return false
  }
  return walk(0, 0)
}

function validateTopic(value: string, allowWildcards: boolean) {
  if (!value || value.length > 255) problem(400, "urn:meshline:problem:validation", "Invalid request", "topic is required")
  const levels = value.split("/")
  for (let i = 0; i < levels.length; i++) {
    const level = levels[i]
    if (!level) problem(400, "urn:meshline:problem:validation", "Invalid request", "topic has an empty level")
    if (level === ">") {
      if (!allowWildcards || i !== levels.length - 1) {
        problem(400, "urn:meshline:problem:validation", "Invalid request", allowWildcards ? "'>' is only valid as the last level" : "publish topic cannot contain wildcards")
      }
      continue
    }
    if (level === "*") {
      if (!allowWildcards) problem(400, "urn:meshline:problem:validation", "Invalid request", "publish topic cannot contain wildcards")
      continue
    }
    if (level.includes("*") || level.includes(">") || level.includes(" ")) {
      problem(400, "urn:meshline:problem:validation", "Invalid request", "wildcard must be a whole level")
    }
  }
}

function manifest(broker: Broker) {
  if (broker.provider === "kubernetes") {
    const name = `meshline-${broker.name}`
    return `apiVersion: apps/v1
kind: Deployment
metadata:
  name: ${name}
  namespace: meshline
  labels:
    app.kubernetes.io/name: meshline-broker
    meshline.dev/broker: ${broker.name}
spec:
  replicas: 1
  selector:
    matchLabels:
      app.kubernetes.io/name: meshline-broker
      meshline.dev/broker: ${broker.name}
  template:
    metadata:
      labels:
        app.kubernetes.io/name: meshline-broker
        meshline.dev/broker: ${broker.name}
    spec:
      containers:
        - name: broker
          image: meshline/broker:1.0.0
          ports:
            - name: messaging
              containerPort: 55555
            - name: health
              containerPort: 8080
          readinessProbe:
            httpGet:
              path: /health
              port: health
          resources:
            requests:
              cpu: 250m
              memory: 512Mi
`
  }
  return `provider: ${broker.provider}
region: ${broker.region}
name: ${broker.name}
plan: ${broker.plan}
note: placement record only. This adapter does not call the cloud API.
`
}

function page<T extends { sequence: number }>(rows: T[], pageSize: number, token: string | null) {
  if (!Number.isInteger(pageSize) || pageSize < 1) {
    problem(400, "urn:meshline:problem:validation", "Invalid request", "pageSize must be at least 1")
  }
  const size = Math.min(pageSize, 100)
  let cursor = Number.MAX_SAFE_INTEGER
  if (token) {
    try {
      cursor = Number(Buffer.from(token, "base64url").toString("utf8"))
      if (!Number.isFinite(cursor) || cursor < 0) throw new Error("bad")
    } catch {
      problem(400, "urn:meshline:problem:validation", "Invalid request", "pageToken is not valid")
    }
  }
  const ordered = rows.filter((row) => row.sequence < cursor).sort((a, b) => b.sequence - a.sequence)
  const items = ordered.slice(0, size)
  const more = ordered.length > size
  const next = more ? Buffer.from(String(items[items.length - 1].sequence), "utf8").toString("base64url") : null
  return { items, nextPageToken: next }
}

function requireMatch(ifMatch: string | null, version: number) {
  if (!ifMatch) problem(412, "urn:meshline:problem:precondition", "Precondition failed", "If-Match is required")
  const token = ifMatch.trim()
  if (token !== `W/"${version}"` && token !== `"${version}"`) {
    problem(412, "urn:meshline:problem:precondition", "Precondition failed", "The resource changed. Refresh it and retry.")
  }
}

export class Engine {
  private seq = 1
  private meshes: Mesh[] = []
  private brokers: Broker[] = []
  private queues: QueueDef[] = []
  private deliveries: Delivery[] = []
  private operations: Operation[] = []
  private incidents: Incident[] = []
  private calls = new Map<string, StoredCall>()
  private published = new Set<string>()

  constructor() {
    this.seed()
  }

  tick() {
    const active = this.operations.filter((op) => op.status === "ACCEPTED" || op.status === "RUNNING")
    for (const operation of active) this.advance(operation)
  }

  handle(method: string, segments: string[], query: URLSearchParams, raw: string, headers: Headers): Result {
    const key = headers.get("idempotency-key")
    const ifMatch = headers.get("if-match")
    const path = "/" + segments.join("/")
    if (method === "GET" && path === "/runtime") {
      return { status: 200, body: { service: "embedded-console", version: "1.0.0", agentAuto: true } }
    }
    if (method === "GET" && path === "/placement-options") {
      return { status: 200, body: Object.entries(REGIONS).map(([provider, regions]) => ({ provider, regions })) }
    }
    if (method === "GET" && path === "/meshes") return { status: 200, body: page(this.meshes, numberParam(query, "pageSize"), query.get("pageToken")) }
    if (method === "POST" && path === "/meshes") return this.idempotent(key, "POST", "/api/v1/meshes", raw, () => this.createMesh(parse(raw)))
    if (method === "GET" && segments[0] === "meshes" && segments.length === 2) {
      const mesh = this.meshes.find((item) => item.id === segments[1])
      if (!mesh) problem(404, "urn:meshline:problem:not-found", "Not found", "No mesh with that id")
      return { status: 200, body: mesh }
    }
    if (method === "GET" && path === "/brokers") {
      this.tick()
      const meshId = query.get("meshId")
      const rows = this.brokers.filter((broker) => broker.actualState !== "ABSENT" && (!meshId || broker.meshId === meshId))
      const sliced = page(rows, numberParam(query, "pageSize"), query.get("pageToken"))
      return { status: 200, body: { items: sliced.items.map((broker) => this.brokerView(broker)), nextPageToken: sliced.nextPageToken } }
    }
    if (method === "POST" && path === "/brokers") return this.idempotent(key, "POST", "/api/v1/brokers", raw, () => this.createBroker(parse(raw)))
    if (segments[0] === "brokers" && segments.length >= 2) {
      return this.brokerRoute(method, segments, raw, key, ifMatch)
    }
    if (method === "GET" && path === "/operations") {
      this.tick()
      const brokerId = query.get("brokerId")
      const rows = this.operations.filter((op) => !brokerId || op.brokerId === brokerId)
      return { status: 200, body: page(rows, numberParam(query, "pageSize"), query.get("pageToken")) }
    }
    if (method === "GET" && segments[0] === "operations" && segments.length === 2) {
      this.tick()
      const operation = this.operations.find((item) => item.id === segments[1])
      if (!operation) problem(404, "urn:meshline:problem:not-found", "Not found", "No operation with that id")
      return { status: 200, body: operation }
    }
    if (method === "GET" && path === "/incidents") {
      const open = query.get("open") !== "false"
      const rows = this.incidents.filter((incident) => !open || incident.acknowledgedAt === null)
      const sliced = page(rows, numberParam(query, "pageSize"), query.get("pageToken"))
      return { status: 200, body: { items: sliced.items.map((incident) => this.incidentView(incident)), nextPageToken: sliced.nextPageToken } }
    }
    if (method === "POST" && segments[0] === "incidents" && segments[2] === "acknowledge") {
      return { status: 200, body: this.acknowledge(segments[1], ifMatch, parse(raw)) }
    }
    problem(404, "urn:meshline:problem:not-found", "Not found", "No such resource")
  }

  private brokerRoute(method: string, segments: string[], raw: string, key: string | null, ifMatch: string | null): Result {
    const id = segments[1]
    const broker = this.brokers.find((item) => item.id === id)
    if (!broker) problem(404, "urn:meshline:problem:not-found", "Not found", "No broker with that id")
    if (method === "GET" && segments.length === 2) {
      this.tick()
      return { status: 200, body: this.brokerView(broker), headers: { ETag: `"${broker.version}"` } }
    }
    if (method === "POST" && segments[2] === "drain" && segments.length === 3) {
      return this.idempotent(key, "POST", `/api/v1/brokers/${id}/drain`, raw, () => this.start(broker, "DRAIN", "DRAINED", "DRAINING", "Draining. Publishes will be rejected once the operation finishes.", () => {
        if (broker.actualState !== "RUNNING" && broker.actualState !== "DEGRADED") {
          problem(409, "urn:meshline:problem:invalid-state", "Invalid state", "Only a running or degraded broker can be drained")
        }
      }))
    }
    if (method === "POST" && segments[2] === "delete" && segments.length === 3) {
      return this.idempotent(key, "POST", `/api/v1/brokers/${id}/delete`, raw, () => this.start(broker, "DELETE", "ABSENT", "DELETING", "Deleting.", () => {
        if (broker.actualState !== "DRAINED" && broker.actualState !== "FAILED") {
          problem(409, "urn:meshline:problem:invalid-state", "Invalid state", "Drain the broker before deleting it")
        }
      }))
    }
    if (method === "POST" && segments[2] === "repair" && segments.length === 3) {
      return this.idempotent(key, "POST", `/api/v1/brokers/${id}/repair`, raw, () => {
        requireMatch(ifMatch, broker.version)
        if (broker.actualState !== "DEGRADED") problem(409, "urn:meshline:problem:invalid-state", "Invalid state", "Only a degraded broker can be repaired")
        if (this.incidents.some((incident) => incident.brokerId === broker.id && incident.acknowledgedAt === null)) {
          problem(409, "urn:meshline:problem:invalid-state", "Invalid state", "Acknowledge the open incident before repairing the broker")
        }
        return this.start(broker, "REPAIR", broker.desiredState, broker.actualState, "Repair accepted. Dead letters stay available for replay.", () => undefined)
      })
    }
    if (method === "POST" && segments[2] === "queues" && segments.length === 3) return { status: 200, body: this.createQueue(broker, parse(raw)) }
    if (method === "POST" && segments[2] === "messages" && segments.length === 3) return { status: 200, body: this.publish(broker, parse(raw)) }
    if (segments[2] === "queues" && segments.length >= 4) return this.queueRoute(method, broker, segments.slice(3), raw)
    problem(404, "urn:meshline:problem:not-found", "Not found", "No such resource")
  }

  private queueRoute(method: string, broker: Broker, rest: string[], raw: string): Result {
    const name = decodeURIComponent(rest[0])
    const queue = this.queues.find((item) => item.brokerId === broker.id && item.name === name)
    if (!queue) problem(400, "urn:meshline:problem:validation", "Invalid request", `unknown queue: ${name}`)
    if (method === "POST" && rest[1] === "receive") {
      const delivery = this.receive(broker, queue)
      if (!delivery) return { status: 204, body: null }
      return { status: 200, body: this.deliveryView(delivery, queue.name) }
    }
    if (method === "POST" && rest[1] === "settle") return { status: 200, body: this.settle(broker, queue, parse(raw)) }
    if (method === "GET" && rest[1] === "dead-letters" && rest.length === 2) {
      return { status: 200, body: this.deliveries.filter((item) => this.owns(item, broker.id, queue.name) && item.state === "dead").map((item) => this.deliveryView(item, queue.name)) }
    }
    if (method === "POST" && rest[1] === "dead-letters" && rest[3] === "replay") {
      this.requireAccepting(broker)
      const messageId = rest[2]
      const delivery = this.deliveries.find((item) => this.owns(item, broker.id, queue.name) && item.state === "dead" && item.messageId === messageId)
      if (!delivery) problem(404, "urn:meshline:problem:not-found", "Not found", "That message is not on the dead-letter list")
      delivery.state = "pending"
      delivery.deliveryCount = 0
      delivery.receipt = null
      delivery.deadReason = null
      return { status: 200, body: { messageId, replayed: true } }
    }
    problem(404, "urn:meshline:problem:not-found", "Not found", "No such resource")
  }

  private createMesh(body: Record<string, unknown>): Result {
    const name = stringField(body, "name")
    const description = stringField(body, "description")
    const environment = stringField(body, "environment")
    if (!NAME.test(name) || description.length === 0 || description.length > 400 || !["production", "staging", "development"].includes(environment)) {
      problem(400, "urn:meshline:problem:validation", "Invalid request", "mesh name, description, or environment is not valid")
    }
    if (this.meshes.some((mesh) => mesh.name === name)) {
      problem(409, "urn:meshline:problem:conflict", "Name in use", `A mesh named ${name} already exists`)
    }
    const mesh: Mesh = { id: crypto.randomUUID(), name, description, environment, sequence: this.seq++, createdAt: nowIso() }
    this.meshes.push(mesh)
    return { status: 201, body: mesh, headers: { Location: `/api/v1/meshes/${mesh.id}` } }
  }

  private createBroker(body: Record<string, unknown>): Result {
    const meshId = stringField(body, "meshId")
    const name = stringField(body, "name")
    const provider = stringField(body, "provider")
    const region = stringField(body, "region")
    const plan = stringField(body, "plan")
    if (!this.meshes.some((mesh) => mesh.id === meshId)) problem(404, "urn:meshline:problem:not-found", "Not found", "No mesh with that id")
    if (!NAME.test(name) || !["developer", "business"].includes(plan)) {
      problem(400, "urn:meshline:problem:validation", "Invalid request", "broker name or plan is not valid")
    }
    const regions = REGIONS[provider]
    if (!regions) problem(400, "urn:meshline:problem:validation", "Invalid request", "provider is not valid")
    if (!regions.includes(region)) {
      problem(400, "urn:meshline:problem:validation", "Invalid request", `region ${region} is not enabled for ${provider}. Enabled: ${regions.join(", ")}`)
    }
    if (this.brokers.some((broker) => broker.meshId === meshId && broker.name === name)) {
      problem(409, "urn:meshline:problem:conflict", "Name in use", "That broker name is already used on this mesh")
    }
    const broker = this.addBroker(meshId, name, provider, region, plan, "RUNNING", "PROVISIONING", "Accepted. The cloud agent has not placed this broker yet.")
    const operation = this.operation(broker.id, "PROVISION")
    return { status: 202, body: operation, headers: { Location: `/api/v1/operations/${operation.id}` } }
  }

  private start(broker: Broker, kind: string, desired: string, actual: string, message: string, check: () => void): Result {
    check()
    if (this.operations.some((op) => op.brokerId === broker.id && (op.status === "ACCEPTED" || op.status === "RUNNING"))) {
      problem(409, "urn:meshline:problem:invalid-state", "Invalid state", "A long-running operation is already in progress for this broker")
    }
    broker.desiredState = desired
    broker.actualState = actual
    broker.statusMessage = message
    broker.updatedAt = nowIso()
    broker.version += 1
    const operation = this.operation(broker.id, kind)
    return { status: 202, body: operation, headers: { Location: `/api/v1/operations/${operation.id}` } }
  }

  private createQueue(broker: Broker, body: Record<string, unknown>) {
    this.requireAccepting(broker)
    const name = stringField(body, "name")
    const filter = stringField(body, "filter")
    const maxDeliveries = body.maxDeliveries
    if (!QUEUE.test(name) || typeof maxDeliveries !== "number" || maxDeliveries < 1 || maxDeliveries > 20) {
      problem(400, "urn:meshline:problem:validation", "Invalid request", "queue name or maxDeliveries is not valid")
    }
    validateTopic(filter, true)
    if (this.queues.some((queue) => queue.brokerId === broker.id && queue.name === name)) {
      problem(409, "urn:meshline:problem:conflict", "Name in use", "That queue already exists on this broker")
    }
    this.queues.push({ brokerId: broker.id, name, filter, maxDeliveries })
    return { name, filter, maxDeliveries, pending: 0, inflight: 0, dead: 0 }
  }

  private publish(broker: Broker, body: Record<string, unknown>) {
    this.requireAccepting(broker)
    const topic = stringField(body, "topic")
    if (typeof body.payload !== "string" || body.payload.length > 32768) {
      problem(400, "urn:meshline:problem:validation", "Invalid request", "payload is required and must be 32KB or smaller")
    }
    validateTopic(topic, false)
    const messageId = typeof body.messageId === "string" && body.messageId ? body.messageId : crypto.randomUUID()
    if (!/^[0-9a-f-]{36}$/i.test(messageId)) problem(400, "urn:meshline:problem:validation", "Invalid request", "message id must be a UUID")
    const stamp = `${broker.id}:${messageId}`
    if (this.published.has(stamp)) {
      const deliveredTo = this.queues.filter((queue) => queue.brokerId === broker.id && matches(queue.filter, topic)).length
      return { messageId, deliveredTo, duplicate: true }
    }
    const targets = this.queues.filter((queue) => queue.brokerId === broker.id && matches(queue.filter, topic))
    this.published.add(stamp)
    for (const queue of targets) {
      this.deliveries.push({
        brokerId: broker.id,
        queueName: queue.name,
        messageId,
        topic,
        payload: body.payload,
        deliveryCount: 0,
        receipt: null,
        deadReason: null,
        state: "pending",
        lockedUntil: 0,
      })
    }
    return { messageId, deliveredTo: targets.length, duplicate: false }
  }

  private receive(broker: Broker, queue: QueueDef) {
    this.requireAccepting(broker)
    this.reclaim(broker.id, queue.name)
    const next = this.deliveries.find((item) => this.owns(item, broker.id, queue.name) && item.state === "pending")
    if (!next) return null
    next.state = "inflight"
    next.deliveryCount += 1
    next.receipt = crypto.randomUUID()
    next.lockedUntil = Date.now() + 30_000
    return next
  }

  private settle(broker: Broker, queue: QueueDef, body: Record<string, unknown>) {
    this.requireAccepting(broker)
    const receipt = stringField(body, "receipt")
    const outcome = stringField(body, "outcome")
    this.reclaim(broker.id, queue.name)
    const delivery = this.deliveries.find((item) => this.owns(item, broker.id, queue.name) && item.state === "inflight" && item.receipt === receipt)
    if (!delivery) {
      problem(409, "urn:meshline:problem:unknown-receipt", "Unknown receipt", "That receipt is not in flight. It was already settled, or the consumer lock expired.")
    }
    if (outcome === "ack") {
      delivery.state = "dead"
      this.deliveries.splice(this.deliveries.indexOf(delivery), 1)
      return { outcome: "ACKED" }
    }
    if (outcome !== "nack") problem(400, "urn:meshline:problem:validation", "Invalid request", "outcome must be ack or nack")
    if (delivery.deliveryCount >= queue.maxDeliveries) {
      delivery.state = "dead"
      delivery.receipt = null
      delivery.deadReason = `consumer failed after ${delivery.deliveryCount} deliveries`
      this.openIncident(broker, queue.name)
      if (broker.actualState === "RUNNING") {
        broker.actualState = "DEGRADED"
        broker.statusMessage = "A queue is dead-lettering. Guaranteed traffic is still accepted."
        broker.version += 1
        broker.updatedAt = nowIso()
      }
      return { outcome: "DEAD_LETTERED" }
    }
    delivery.state = "pending"
    delivery.receipt = null
    return { outcome: "REQUEUED" }
  }

  private acknowledge(id: string, ifMatch: string | null, body: Record<string, unknown>) {
    const incident = this.incidents.find((item) => item.id === id)
    if (!incident) problem(404, "urn:meshline:problem:not-found", "Not found", "No incident with that id")
    requireMatch(ifMatch, incident.version)
    const note = stringField(body, "note")
    if (!note || note.length > 500) problem(400, "urn:meshline:problem:validation", "Invalid request", "note is required")
    if (incident.acknowledgedAt) problem(409, "urn:meshline:problem:invalid-state", "Invalid state", "Incident is already acknowledged")
    incident.acknowledgedAt = nowIso()
    incident.acknowledgement = note
    incident.version += 1
    return this.incidentView(incident)
  }

  private advance(operation: Operation) {
    const broker = this.brokers.find((item) => item.id === operation.brokerId)
    if (!broker) {
      operation.status = "FAILED"
      operation.error = "Broker no longer exists"
      return
    }
    const at = nowIso()
    if (operation.phase === "accepted") {
      operation.status = "RUNNING"
      operation.phase = "allocating"
      operation.progress = 35
    } else if (operation.phase === "allocating") {
      if (operation.kind === "PROVISION") {
        broker.placementResourceId = `${broker.provider}:${broker.region}:${broker.name}`
        broker.placementManifest = manifest(broker)
      }
      operation.phase = "configuring"
      operation.progress = 70
    } else if (operation.phase === "configuring") {
      if (operation.kind === "PROVISION") {
        broker.actualState = "RUNNING"
        broker.statusMessage = "Broker is accepting guaranteed traffic."
      } else if (operation.kind === "DRAIN") {
        broker.actualState = "DRAINED"
        broker.statusMessage = "Drained. Publishes are rejected. Queues are kept for inspection."
      } else if (operation.kind === "DELETE") {
        broker.actualState = "ABSENT"
        broker.statusMessage = "Deleted."
      } else if (operation.kind === "REPAIR") {
        broker.actualState = "RUNNING"
        broker.statusMessage = "Repaired. Dead letters were kept for replay."
      }
      operation.status = "SUCCEEDED"
      operation.phase = "ready"
      operation.progress = 100
      broker.version += 1
    }
    operation.updatedAt = at
    broker.updatedAt = at
  }

  private operation(brokerId: string, kind: string): Operation {
    const operation: Operation = {
      id: crypto.randomUUID(),
      brokerId,
      kind,
      status: "ACCEPTED",
      phase: "accepted",
      progress: 5,
      error: null,
      sequence: this.seq++,
      createdAt: nowIso(),
      updatedAt: nowIso(),
    }
    this.operations.push(operation)
    return operation
  }

  private addBroker(meshId: string, name: string, provider: string, region: string, plan: string, desired: string, actual: string, status: string) {
    const broker: Broker = {
      id: crypto.randomUUID(),
      meshId,
      name,
      provider,
      region,
      plan,
      desiredState: desired,
      actualState: actual,
      statusMessage: status,
      placementResourceId: actual === "RUNNING" ? `${provider}:${region}:${name}` : null,
      placementManifest: null,
      version: 0,
      sequence: this.seq++,
      createdAt: nowIso(),
      updatedAt: nowIso(),
    }
    if (actual === "RUNNING") broker.placementManifest = manifest(broker)
    this.brokers.push(broker)
    return broker
  }

  private brokerView(broker: Broker) {
    const queues = this.queues.filter((queue) => queue.brokerId === broker.id).map((queue) => ({
      name: queue.name,
      filter: queue.filter,
      maxDeliveries: queue.maxDeliveries,
      pending: this.deliveries.filter((item) => this.owns(item, broker.id, queue.name) && item.state === "pending").length,
      inflight: this.deliveries.filter((item) => this.owns(item, broker.id, queue.name) && item.state === "inflight").length,
      dead: this.deliveries.filter((item) => this.owns(item, broker.id, queue.name) && item.state === "dead").length,
    }))
    return { ...broker, queues }
  }

  private incidentView(incident: Incident) {
    return { ...incident, open: incident.acknowledgedAt === null }
  }

  private deliveryView(delivery: Delivery, queue: string) {
    return {
      messageId: delivery.messageId,
      topic: delivery.topic,
      payload: delivery.payload,
      deliveryCount: delivery.deliveryCount,
      receipt: delivery.receipt,
      queue,
      deadReason: delivery.deadReason,
    }
  }

  private owns(delivery: Delivery, brokerId: string, queue: string) {
    return delivery.brokerId === brokerId && delivery.queueName === queue
  }

  private requireAccepting(broker: Broker) {
    if (broker.actualState !== "RUNNING" && broker.actualState !== "DEGRADED") {
      problem(409, "urn:meshline:problem:invalid-state", "Invalid state", `Broker is ${broker.actualState} and is not accepting traffic`)
    }
  }

  private reclaim(brokerId: string, queue: string) {
    const queueDef = this.queues.find((item) => item.brokerId === brokerId && item.name === queue)
    if (!queueDef) return
    const broker = this.brokers.find((item) => item.id === brokerId)
    for (const delivery of this.deliveries) {
      if (!this.owns(delivery, brokerId, queue) || delivery.state !== "inflight") continue
      if (Date.now() < delivery.lockedUntil) continue
      if (delivery.deliveryCount >= queueDef.maxDeliveries) {
        delivery.state = "dead"
        delivery.deadReason = `consumer failed after ${delivery.deliveryCount} deliveries`
        delivery.receipt = null
        if (broker) this.openIncident(broker, queue)
      } else {
        delivery.state = "pending"
        delivery.receipt = null
      }
    }
  }

  private openIncident(broker: Broker, queueName: string) {
    if (this.incidents.some((incident) => incident.brokerId === broker.id && incident.queueName === queueName && incident.acknowledgedAt === null)) return
    this.incidents.push({
      id: crypto.randomUUID(),
      brokerId: broker.id,
      queueName,
      title: "Guaranteed messages reached the dead-letter queue",
      detail: `Consumers on ${queueName} failed the message until max deliveries. Last payload was kept on the dead-letter list.`,
      impact: "This queue is not completing work. Other queues on the mesh are unaffected.",
      version: 0,
      sequence: this.seq++,
      openedAt: nowIso(),
      acknowledgedAt: null,
      acknowledgement: null,
    })
  }

  private idempotent(key: string | null, method: string, path: string, raw: string, work: () => Result): Result {
    if (!key || key.length > 128 || /[\u0000-\u001f]/.test(key)) {
      problem(400, "urn:meshline:problem:validation", "Invalid request", "Idempotency-Key is required, at most 128 characters, and cannot contain control characters")
    }
    const fingerprint = `${method}\n${path}\n${raw ?? ""}`
    const existing = this.calls.get(key)
    if (existing) {
      if (existing.fingerprint !== fingerprint) {
        problem(409, "urn:meshline:problem:idempotency-mismatch", "Idempotency key already used", "This Idempotency-Key was used for a different request. Send a new key for a new operation.")
      }
      return { status: existing.status, body: existing.body, headers: { ...(existing.location ? { Location: existing.location } : {}), "Idempotent-Replayed": "true" } }
    }
    const result = work()
    if (result.status >= 200 && result.status < 300) {
      this.calls.set(key, { fingerprint, status: result.status, body: result.body, location: result.headers?.Location })
    }
    return result
  }

  private seed() {
    const production = this.addMesh("payments-prod", "Card authorization and settlement for Northline Payments. Production traffic from the Ottawa and Montreal regions.", "production")
    this.addMesh("payments-staging", "Release candidate mesh. Empty until the next cut is placed.", "staging")
    const auth = this.addBroker(production.id, "auth-ca-central", "aws", "ca-central-1", "business", "RUNNING", "RUNNING", "Broker is accepting guaranteed traffic.")
    this.queues.push({ brokerId: auth.id, name: "auth.decision", filter: "payments/cards/>", maxDeliveries: 5 })
    this.publish(auth, { topic: "payments/cards/auth", payload: '{"authorizationId":"auth_7f3a","result":"approved","amountCents":1820,"currency":"CAD"}' })
    this.publish(auth, { topic: "payments/cards/auth", payload: '{"authorizationId":"auth_91c2","result":"declined","amountCents":6400,"currency":"CAD"}' })
    const settle = this.addBroker(production.id, "settle-gcp", "gcp", "northamerica-northeast1", "business", "RUNNING", "RUNNING", "Broker is accepting guaranteed traffic.")
    this.queues.push({ brokerId: settle.id, name: "settlement.inbound", filter: "payments/settlement/>", maxDeliveries: 3 })
    for (const payload of [
      '{"instructionId":"set_2201","merchant":"northline-merchant","amountCents":1820,"currency":"CAD"}',
      '{"instructionId":"set_2202","merchant":"northline-merchant","amountCents":6400,"currency":"CAD"}',
    ]) {
      this.publish(settle, { topic: "payments/settlement/post", payload })
      for (let attempt = 0; attempt < 3; attempt++) {
        const delivery = this.receive(settle, this.queues.find((queue) => queue.brokerId === settle.id)!)
        if (!delivery?.receipt) throw new Error("seed failed")
        this.settle(settle, this.queues.find((queue) => queue.brokerId === settle.id)!, { receipt: delivery.receipt, outcome: "nack" })
      }
    }
    const ledger = this.addBroker(production.id, "ledger-k8s", "kubernetes", "ottawa-eks", "business", "RUNNING", "PROVISIONING", "Accepted. The cloud agent has not placed this broker yet.")
    this.operation(ledger.id, "PROVISION")
  }

  private addMesh(name: string, description: string, environment: string) {
    const mesh: Mesh = { id: crypto.randomUUID(), name, description, environment, sequence: this.seq++, createdAt: nowIso() }
    this.meshes.push(mesh)
    return mesh
  }
}

function numberParam(query: URLSearchParams, name: string) {
  const raw = query.get(name)
  if (raw === null) return 20
  return Number(raw)
}

function parse(raw: string): Record<string, unknown> {
  if (!raw || !raw.trim()) return {}
  try {
    const value = JSON.parse(raw) as unknown
    if (!value || typeof value !== "object" || Array.isArray(value)) throw new Error("object")
    return value as Record<string, unknown>
  } catch {
    problem(400, "urn:meshline:problem:validation", "Invalid request", "Request body is not valid JSON")
  }
}

function stringField(body: Record<string, unknown>, name: string) {
  const value = body[name]
  if (typeof value !== "string") problem(400, "urn:meshline:problem:validation", "Invalid request", `${name} is required`)
  return value
}

const globalEngine = globalThis as unknown as { __meshline?: Engine }

export function getEngine() {
  if (!globalEngine.__meshline) {
    globalEngine.__meshline = new Engine()
    setInterval(() => globalEngine.__meshline?.tick(), 800)
  }
  return globalEngine.__meshline
}
