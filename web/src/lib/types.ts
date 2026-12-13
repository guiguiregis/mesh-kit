export type Mesh = {
  id: string
  name: string
  description: string
  environment: string
  createdAt: string
}

export type QueueInfo = {
  name: string
  filter: string
  maxDeliveries: number
  pending: number
  inflight: number
  dead: number
}

export type Broker = {
  id: string
  meshId: string
  name: string
  provider: string
  region: string
  plan: string
  desiredState: string
  actualState: string
  statusMessage: string | null
  placementResourceId: string | null
  placementManifest: string | null
  version: number
  createdAt: string
  updatedAt: string
  queues: QueueInfo[]
}

export type Operation = {
  id: string
  brokerId: string
  kind: string
  status: string
  phase: string
  progress: number
  error: string | null
  createdAt: string
  updatedAt: string
}

export type Incident = {
  id: string
  brokerId: string
  queueName: string
  title: string
  detail: string
  impact: string
  version: number
  openedAt: string
  acknowledgedAt: string | null
  acknowledgement: string | null
  open: boolean
}

export type Page<T> = { items: T[]; nextPageToken: string | null }

export type RuntimeInfo = { service: string; version: string; agentAuto: boolean }

export type PlacementOption = { provider: string; regions: string[] }

export type Delivery = {
  messageId: string
  topic: string
  payload: string
  deliveryCount: number
  receipt: string | null
  queue: string
  deadReason: string | null
}
