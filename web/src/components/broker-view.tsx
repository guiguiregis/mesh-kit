"use client"

import { useEffect, useState } from "react"
import { toast } from "sonner"
import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { Textarea } from "@/components/ui/textarea"
import { StateLamp } from "@/components/state-lamp"
import { api } from "@/lib/api"
import type { Broker, Delivery, Operation, Page } from "@/lib/types"

export function BrokerView({ id }: { id: string }) {
  const [broker, setBroker] = useState<Broker | null>(null)
  const [etag, setEtag] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [topic, setTopic] = useState("payments/cards/auth")
  const [payload, setPayload] = useState('{"authorizationId":"auth_44e0","result":"approved","amountCents":2500,"currency":"CAD"}')
  const [held, setHeld] = useState<Delivery | null>(null)
  const [dead, setDead] = useState<Delivery[]>([])
  const [queue, setQueue] = useState("")
  const [operation, setOperation] = useState<Operation | null>(null)

  async function load() {
    try {
      const result = await api<Broker>(`/api/v1/brokers/${id}`)
      setBroker(result.body)
      setEtag(result.etag)
      setError(null)
      setQueue((current) => current || result.body.queues[0]?.name || "")
      const ops = await api<Page<Operation>>(`/api/v1/operations?brokerId=${id}&pageSize=5`)
      setOperation(ops.body.items.find((item) => item.status === "ACCEPTED" || item.status === "RUNNING") ?? ops.body.items[0] ?? null)
    } catch (err) {
      setError(err instanceof Error ? err.message : "This broker could not be loaded.")
    }
  }

  useEffect(() => {
    void load()
    const timer = setInterval(() => void load(), 1500)
    return () => clearInterval(timer)
  }, [id])

  useEffect(() => {
    if (!queue) return
    void api<Delivery[]>(`/api/v1/brokers/${id}/queues/${encodeURIComponent(queue)}/dead-letters`)
      .then((result) => setDead(result.body))
      .catch(() => setDead([]))
  }, [id, queue, broker?.updatedAt, broker?.actualState])

  const selected = broker?.queues.find((item) => item.name === queue) ?? broker?.queues[0]

  async function publish() {
    try {
      const result = await api<{ deliveredTo: number; duplicate: boolean }>(`/api/v1/brokers/${id}/messages`, { body: { topic, payload } })
      toast.success(result.body.duplicate ? "Duplicate publish ignored" : `Delivered to ${result.body.deliveredTo} queue${result.body.deliveredTo === 1 ? "" : "s"}`)
      await load()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "Publish failed")
    }
  }

  async function receive() {
    if (!selected) return
    try {
      const result = await api<Delivery | null>(`/api/v1/brokers/${id}/queues/${encodeURIComponent(selected.name)}/receive`, { method: "POST" })
      if (result.status === 204 || !result.body) {
        toast.message("Queue is empty")
        setHeld(null)
      } else {
        setHeld(result.body)
      }
      await load()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "Receive failed")
    }
  }

  async function settle(outcome: "ack" | "nack") {
    if (!held?.receipt || !selected) return
    try {
      const result = await api<{ outcome: string }>(`/api/v1/brokers/${id}/queues/${encodeURIComponent(selected.name)}/settle`, {
        body: { receipt: held.receipt, outcome },
      })
      toast.success(result.body.outcome === "DEAD_LETTERED" ? "Moved to the dead-letter list" : result.body.outcome === "REQUEUED" ? "Requeued for another delivery" : "Acknowledged")
      setHeld(null)
      await load()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "Settle failed")
    }
  }

  async function act(path: string, key: string, ifMatch?: string) {
    try {
      await api(`/api/v1/brokers/${id}/${path}`, { key, ifMatch, body: {} })
      toast.success("Operation accepted")
      await load()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "The broker refused that change")
    }
  }

  async function replay(messageId: string) {
    if (!selected) return
    try {
      await api(`/api/v1/brokers/${id}/queues/${encodeURIComponent(selected.name)}/dead-letters/${messageId}/replay`, { method: "POST" })
      toast.success("Message is pending again")
      await load()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "Replay failed")
    }
  }

  if (error && !broker) {
    return (
      <div className="rounded-lg border border-destructive/40 px-4 py-4 text-sm">
        <p>{error}</p>
        <Button className="mt-3" variant="outline" onClick={() => void load()}>Retry</Button>
      </div>
    )
  }
  if (!broker) return <p className="text-sm text-muted-foreground">Loading broker…</p>

  return (
    <div className="mx-auto max-w-6xl">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <p className="mono text-xs text-muted-foreground">{broker.provider} · {broker.region} · {broker.plan}</p>
          <h1 className="mt-1 text-3xl font-medium tracking-tight">{broker.name}</h1>
          <p className="mt-2 max-w-2xl text-sm text-muted-foreground">{broker.statusMessage}</p>
        </div>
        <StateLamp state={broker.actualState} />
      </div>

      {operation && (
        <div className="mt-5 rounded-lg border border-border bg-card px-4 py-3">
          <div className="flex justify-between text-xs text-muted-foreground">
            <span>{operation.kind} · {operation.status} · {operation.phase}</span>
            <span className="mono">{operation.progress}%</span>
          </div>
          <div className="mt-2 h-1.5 overflow-hidden rounded-full bg-muted">
            <div className="h-full bg-primary" style={{ width: `${operation.progress}%` }} />
          </div>
          {operation.error && <p className="mt-2 text-sm text-destructive">{operation.error}</p>}
        </div>
      )}

      <div className="mt-4 flex flex-wrap gap-2">
        <Button variant="outline" onClick={() => void act("drain", crypto.randomUUID())}>Drain</Button>
        <Button variant="outline" onClick={() => void act("repair", crypto.randomUUID(), etag ?? undefined)}>Repair</Button>
        <Button variant="destructive" onClick={() => void act("delete", crypto.randomUUID())}>Delete</Button>
      </div>

      <section className="mt-8">
        <h2 className="text-sm font-medium">Queues</h2>
        {broker.queues.length === 0 ? (
          <p className="mt-2 text-sm text-muted-foreground">No queues yet. Add one after the broker is running.</p>
        ) : (
          <div className="mt-3 flex flex-wrap gap-2">
            {broker.queues.map((item) => (
              <button
                key={item.name}
                type="button"
                onClick={() => setQueue(item.name)}
                className={`rounded-lg border px-3 py-2 text-left ${item.name === selected?.name ? "border-primary" : "border-border"}`}
              >
                <p className="mono text-sm">{item.name}</p>
                <p className="mono mt-1 text-xs text-muted-foreground">{item.filter}</p>
                <p className="mt-1 text-xs text-muted-foreground">pending {item.pending} · inflight {item.inflight} · dead {item.dead}</p>
              </button>
            ))}
          </div>
        )}
      </section>

      <section className="mt-8 grid gap-6 lg:grid-cols-2">
        <div className="rounded-lg border border-border bg-card p-4">
          <h2 className="text-sm font-medium">Publish</h2>
          <p className="mt-1 text-sm text-muted-foreground">A topic is not a queue. It fans out to every queue whose filter matches.</p>
          <label className="mt-3 grid gap-1 text-sm">
            Topic
            <Input value={topic} onChange={(event) => setTopic(event.target.value)} />
          </label>
          <label className="mt-3 grid gap-1 text-sm">
            Payload
            <Textarea value={payload} onChange={(event) => setPayload(event.target.value)} rows={4} className="mono" />
          </label>
          <Button className="mt-3" onClick={() => void publish()}>Publish</Button>
        </div>
        <div className="rounded-lg border border-border bg-card p-4">
          <h2 className="text-sm font-medium">Consumer</h2>
          <p className="mt-1 text-sm text-muted-foreground">
            Receive holds the message for 30 seconds. Ack removes it. Nack requeues it, and the last allowed failure moves it to the dead-letter list.
          </p>
          <div className="mt-3 flex gap-2">
            <Button variant="outline" onClick={() => void receive()} disabled={!selected}>Receive</Button>
            <Button variant="outline" onClick={() => void settle("ack")} disabled={!held}>Ack</Button>
            <Button variant="outline" onClick={() => void settle("nack")} disabled={!held}>Nack</Button>
          </div>
          {held ? (
            <pre className="mono mt-3 overflow-auto rounded-md bg-background p-3 text-xs">{held.payload}{"\n"}delivery {held.deliveryCount}</pre>
          ) : (
            <p className="mt-3 text-sm text-muted-foreground">Nothing in hand.</p>
          )}
        </div>
      </section>

      <section className="mt-8">
        <h2 className="text-sm font-medium">Dead letters{selected ? ` · ${selected.name}` : ""}</h2>
        {dead.length === 0 ? (
          <p className="mt-2 text-sm text-muted-foreground">None on this queue.</p>
        ) : (
          <ul className="mt-3 grid gap-2">
            {dead.map((item) => (
              <li key={item.messageId} className="flex flex-col gap-2 rounded-lg border border-border px-3 py-3 sm:flex-row sm:items-center sm:justify-between">
                <div>
                  <p className="mono text-xs">{item.messageId}</p>
                  <p className="mt-1 text-sm text-muted-foreground">{item.deadReason}</p>
                </div>
                <Button variant="outline" onClick={() => void replay(item.messageId)}>Replay</Button>
              </li>
            ))}
          </ul>
        )}
      </section>

      {broker.placementManifest && (
        <section className="mt-8">
          <h2 className="text-sm font-medium">Placement</h2>
          <p className="mono mt-1 text-xs text-muted-foreground">{broker.placementResourceId}</p>
          <pre className="mono mt-3 overflow-auto rounded-lg border border-border bg-card p-4 text-xs leading-relaxed">{broker.placementManifest}</pre>
        </section>
      )}
    </div>
  )
}
