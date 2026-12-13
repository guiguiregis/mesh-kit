"use client"

import Link from "next/link"
import { useEffect, useMemo, useState, type ReactNode } from "react"
import { toast } from "sonner"
import { Button } from "@/components/ui/button"
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog"
import { Input } from "@/components/ui/input"
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select"
import { api } from "@/lib/api"
import type { Broker, Incident, Mesh, Operation, Page, PlacementOption, RuntimeInfo } from "@/lib/types"
import { StateLamp } from "@/components/state-lamp"

export function Dashboard() {
  const [meshes, setMeshes] = useState<Mesh[] | null>(null)
  const [brokers, setBrokers] = useState<Broker[] | null>(null)
  const [incidents, setIncidents] = useState<Incident[] | null>(null)
  const [runtime, setRuntime] = useState<RuntimeInfo | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [meshId, setMeshId] = useState<string>("all")
  const [open, setOpen] = useState(false)

  async function load() {
    try {
      const [meshPage, brokerPage, incidentPage, runtimeInfo] = await Promise.all([
        api<Page<Mesh>>("/api/v1/meshes?pageSize=20"),
        api<Page<Broker>>(meshId === "all" ? "/api/v1/brokers?pageSize=50" : `/api/v1/brokers?pageSize=50&meshId=${meshId}`),
        api<Page<Incident>>("/api/v1/incidents?open=true&pageSize=20"),
        api<RuntimeInfo>("/api/v1/runtime"),
      ])
      setMeshes(meshPage.body.items)
      setBrokers(brokerPage.body.items)
      setIncidents(incidentPage.body.items)
      setRuntime(runtimeInfo.body)
      setError(null)
    } catch (err) {
      setError(err instanceof Error ? err.message : "The mesh could not be loaded.")
    }
  }

  useEffect(() => {
    void load()
    const id = setInterval(() => void load(), 1500)
    return () => clearInterval(id)
  }, [meshId])

  const counts = useMemo(() => {
    const list = brokers ?? []
    return {
      running: list.filter((broker) => broker.actualState === "RUNNING").length,
      degraded: list.filter((broker) => broker.actualState === "DEGRADED").length,
      moving: list.filter((broker) => ["PROVISIONING", "DRAINING", "DELETING"].includes(broker.actualState)).length,
    }
  }, [brokers])

  return (
    <div className="mx-auto max-w-6xl">
      <header className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p className="mono text-xs text-muted-foreground">Ottawa control plane</p>
          <h1 className="mt-1 text-3xl font-medium tracking-tight">Event mesh</h1>
          <p className="mt-2 max-w-2xl text-sm text-muted-foreground">
            Brokers for card authorization and settlement. The cloud agent places each broker, then guaranteed messages stay on the queue until a consumer settles them.
          </p>
        </div>
        <Button onClick={() => setOpen(true)}>Provision broker</Button>
      </header>

      {runtime && (
        <p className="mono mt-4 text-xs text-muted-foreground">
          Runtime {runtime.service} {runtime.version}
          {runtime.service === "embedded-console" ? " · sample mesh, this process only" : " · home-cloud"}
        </p>
      )}

      {error && (
        <div className="mt-6 rounded-lg border border-destructive/40 bg-destructive/10 px-4 py-3 text-sm">
          <p>{error}</p>
          <Button className="mt-3" variant="outline" onClick={() => void load()}>Retry</Button>
        </div>
      )}

      {!brokers && !error && <p className="mt-8 text-sm text-muted-foreground">Loading the mesh…</p>}

      {brokers && meshes && (
        <>
          <section className="mt-6 grid grid-cols-2 gap-3 md:grid-cols-4">
            <Stat label="Meshes" value={String(meshes.length)} />
            <Stat label="Running" value={String(counts.running)} />
            <Stat label="Degraded" value={String(counts.degraded)} />
            <Stat label="In flight" value={String(counts.moving)} />
          </section>

          <div className="mt-5 flex flex-wrap gap-2">
            <Filter active={meshId === "all"} onClick={() => setMeshId("all")}>All meshes</Filter>
            {meshes.map((mesh) => (
              <Filter key={mesh.id} active={meshId === mesh.id} onClick={() => setMeshId(mesh.id)}>{mesh.name}</Filter>
            ))}
          </div>

          {incidents && incidents.length > 0 && (
            <Link href="/incidents" className="mt-5 block rounded-lg border border-primary/40 bg-primary/10 px-4 py-3">
              <p className="text-sm font-medium">{incidents.length} open incident{incidents.length === 1 ? "" : "s"}</p>
              <p className="mt-1 text-sm text-muted-foreground">{incidents[0].title} · {incidents[0].queueName}</p>
            </Link>
          )}

          {brokers.length === 0 ? (
            <div className="mt-8 rounded-lg border border-dashed border-border px-4 py-10 text-center">
              <p className="text-sm">No brokers on this mesh yet.</p>
              <p className="mt-1 text-sm text-muted-foreground">Provision one when you are ready to accept traffic.</p>
            </div>
          ) : (
            <ul className="mt-5 grid gap-3 lg:grid-cols-2">
              {brokers.map((broker) => {
                const mesh = meshes.find((item) => item.id === broker.meshId)
                const depth = broker.queues.reduce((sum, queue) => sum + queue.pending + queue.inflight + queue.dead, 0)
                return (
                  <li key={broker.id}>
                    <Link href={`/brokers/${broker.id}`} className="block rounded-lg border border-border bg-card px-4 py-4 hover:border-primary/50">
                      <div className="flex items-start justify-between gap-3">
                        <div>
                          <p className="font-medium">{broker.name}</p>
                          <p className="mono mt-1 text-xs text-muted-foreground">{broker.provider} · {broker.region} · {mesh?.name}</p>
                        </div>
                        <StateLamp state={broker.actualState} />
                      </div>
                      <p className="mt-3 text-sm text-muted-foreground">{broker.statusMessage}</p>
                      <p className="mono mt-3 text-xs text-muted-foreground">{broker.queues.length} queues · {depth} messages</p>
                    </Link>
                  </li>
                )
              })}
            </ul>
          )}
        </>
      )}

      {meshes && <ProvisionDialog open={open} onOpenChange={setOpen} meshes={meshes} onCreated={() => void load()} />}
    </div>
  )
}

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-lg border border-border bg-card px-4 py-3">
      <p className="text-xs text-muted-foreground">{label}</p>
      <p className="mono mt-1 text-2xl">{value}</p>
    </div>
  )
}

function Filter({ active, onClick, children }: { active: boolean; onClick: () => void; children: ReactNode }) {
  return (
    <button
      type="button"
      onClick={onClick}
      className={`rounded-full border px-3 py-1 text-xs ${active ? "border-primary bg-primary text-primary-foreground" : "border-border text-muted-foreground"}`}
    >
      {children}
    </button>
  )
}

function ProvisionDialog({ open, onOpenChange, meshes, onCreated }: { open: boolean; onOpenChange: (open: boolean) => void; meshes: Mesh[]; onCreated: () => void }) {
  const [options, setOptions] = useState<PlacementOption[]>([])
  const production = meshes.find((mesh) => mesh.environment === "production") ?? meshes[0]
  const [meshName, setMeshName] = useState(production?.name ?? "")
  const [name, setName] = useState("")
  const [provider, setProvider] = useState("aws")
  const [region, setRegion] = useState("ca-central-1")
  const [plan, setPlan] = useState("developer")
  const [busy, setBusy] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)
  const [operation, setOperation] = useState<Operation | null>(null)
  const [idempotencyKey, setIdempotencyKey] = useState(() => crypto.randomUUID())

  useEffect(() => {
    if (!open) return
    setIdempotencyKey(crypto.randomUUID())
    setOperation(null)
    setFormError(null)
    setName("")
    const preferred = meshes.find((mesh) => mesh.environment === "production") ?? meshes[0]
    setMeshName(preferred?.name ?? "")
    void api<PlacementOption[]>("/api/v1/placement-options").then((result) => setOptions(result.body)).catch(() => setOptions([]))
    // meshes is the list from the render that opened the dialog. Reloading it must not wipe the form.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open])

  const regions = options.find((option) => option.provider === provider)?.regions ?? []

  useEffect(() => {
    if (!operation || operation.status === "SUCCEEDED" || operation.status === "FAILED") return
    const id = setInterval(() => {
      void api<Operation>(`/api/v1/operations/${operation.id}`).then((result) => {
        setOperation(result.body)
        if (result.body.status === "SUCCEEDED") {
          toast.success(`${name} is accepting traffic`)
          onCreated()
        }
        if (result.body.status === "FAILED") toast.error(result.body.error || "The agent failed")
      })
    }, 800)
    return () => clearInterval(id)
  }, [operation, name, onCreated])

  async function submit() {
    const mesh = meshes.find((item) => item.name === meshName)
    if (!mesh) {
      setFormError("Pick a mesh.")
      return
    }
    setBusy(true)
    setFormError(null)
    try {
      const result = await api<Operation>("/api/v1/brokers", {
        key: idempotencyKey,
        body: { meshId: mesh.id, name, provider, region, plan },
      })
      setOperation(result.body)
      onCreated()
    } catch (err) {
      const message = err instanceof Error ? err.message : "Provision failed"
      setFormError(message)
      toast.error(message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>Provision a broker</DialogTitle>
          <DialogDescription>
            The request returns immediately. The cloud agent places the broker across three steps. Retrying uses the same idempotency key.
          </DialogDescription>
        </DialogHeader>
        <div className="grid gap-3">
          <label className="grid gap-1 text-sm">
            Mesh
            <Select value={meshName} onValueChange={(value) => setMeshName(value ?? "")}>
              <SelectTrigger className="w-full"><SelectValue /></SelectTrigger>
              <SelectContent>
                {meshes.map((mesh) => <SelectItem key={mesh.id} value={mesh.name}>{mesh.name}</SelectItem>)}
              </SelectContent>
            </Select>
          </label>
          <label className="grid gap-1 text-sm">
            Name
            <Input value={name} onChange={(event) => setName(event.target.value)} placeholder="ledger-k8s" />
          </label>
          <div className="grid grid-cols-2 gap-3">
            <label className="grid gap-1 text-sm">
              Provider
              <Select value={provider} onValueChange={(value) => { const next = value ?? "aws"; setProvider(next); const first = options.find((option) => option.provider === next)?.regions[0]; if (first) setRegion(first) }}>
                <SelectTrigger className="w-full"><SelectValue /></SelectTrigger>
                <SelectContent>
                  {(options.length ? options : [{ provider: "aws", regions: [] }, { provider: "azure", regions: [] }, { provider: "gcp", regions: [] }, { provider: "kubernetes", regions: [] }]).map((option) => (
                    <SelectItem key={option.provider} value={option.provider}>{option.provider}</SelectItem>
                  ))}
                </SelectContent>
              </Select>
            </label>
            <label className="grid gap-1 text-sm">
              Region
              <Select value={region} onValueChange={(value) => setRegion(value ?? "")}>
                <SelectTrigger className="w-full"><SelectValue /></SelectTrigger>
                <SelectContent>
                  {(regions.length ? regions : [region]).map((item) => <SelectItem key={item} value={item}>{item}</SelectItem>)}
                </SelectContent>
              </Select>
            </label>
          </div>
          <label className="grid gap-1 text-sm">
            Plan
            <Select value={plan} onValueChange={(value) => setPlan(value ?? "developer")}>
              <SelectTrigger className="w-full"><SelectValue /></SelectTrigger>
              <SelectContent>
                <SelectItem value="developer">developer</SelectItem>
                <SelectItem value="business">business</SelectItem>
              </SelectContent>
            </Select>
          </label>
          {operation && (
            <div>
              <div className="mb-1 flex justify-between text-xs text-muted-foreground">
                <span className="mono">{operation.phase}</span>
                <span className="mono">{operation.progress}%</span>
              </div>
              <div className="h-1.5 overflow-hidden rounded-full bg-muted">
                <div className="h-full bg-primary" style={{ width: `${operation.progress}%` }} />
              </div>
            </div>
          )}
          {formError && <p className="text-sm text-destructive">{formError}</p>}
          <Button disabled={busy || !name || operation !== null} onClick={() => void submit()}>
            {busy ? "Sending…" : operation ? "Accepted" : "Start provision"}
          </Button>
        </div>
      </DialogContent>
    </Dialog>
  )
}
