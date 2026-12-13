"use client"

import Link from "next/link"
import { useEffect, useState } from "react"
import { toast } from "sonner"
import { Button } from "@/components/ui/button"
import { Textarea } from "@/components/ui/textarea"
import { api } from "@/lib/api"
import type { Incident, Page } from "@/lib/types"

export function IncidentsView() {
  const [openOnly, setOpenOnly] = useState(true)
  const [page, setPage] = useState<Page<Incident> | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [notes, setNotes] = useState<Record<string, string>>({})

  async function load() {
    try {
      const result = await api<Page<Incident>>(`/api/v1/incidents?open=${openOnly}&pageSize=20`)
      setPage(result.body)
      setError(null)
    } catch (err) {
      setError(err instanceof Error ? err.message : "Incidents could not be loaded.")
    }
  }

  useEffect(() => {
    void load()
    const id = setInterval(() => void load(), 2000)
    return () => clearInterval(id)
  }, [openOnly])

  async function acknowledge(incident: Incident) {
    const note = (notes[incident.id] || "").trim()
    if (!note) {
      toast.error("Write what you know before acknowledging.")
      return
    }
    try {
      await api(`/api/v1/incidents/${incident.id}/acknowledge`, {
        ifMatch: `"${incident.version}"`,
        body: { note },
      })
      toast.success("Incident acknowledged")
      await load()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "Acknowledge failed")
    }
  }

  return (
    <div className="mx-auto max-w-3xl">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <h1 className="text-3xl font-medium tracking-tight">Incidents</h1>
          <p className="mt-2 text-sm text-muted-foreground">
            Dead-lettered settlement traffic stays visible until someone acknowledges it. Repair stays blocked while the incident is open.
          </p>
        </div>
        <Button variant="outline" onClick={() => setOpenOnly((value) => !value)}>{openOnly ? "Show history" : "Open only"}</Button>
      </div>
      {error && (
        <div className="mt-6 text-sm">
          <p>{error}</p>
          <Button className="mt-3" variant="outline" onClick={() => void load()}>Retry</Button>
        </div>
      )}
      {!page && !error && <p className="mt-6 text-sm text-muted-foreground">Loading incidents…</p>}
      {page && page.items.length === 0 && (
        <p className="mt-6 rounded-lg border border-dashed border-border px-4 py-8 text-center text-sm text-muted-foreground">
          {openOnly ? "No open incidents. Queues are completing their work." : "No incidents have been recorded."}
        </p>
      )}
      <ul className="mt-6 grid gap-4">
        {page?.items.map((incident) => (
          <li key={incident.id} className="rounded-lg border border-border bg-card px-4 py-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <p className="font-medium">{incident.title}</p>
              <span className="text-xs text-muted-foreground">{incident.open ? "Open" : "Acknowledged"}</span>
            </div>
            <p className="mono mt-1 text-xs text-muted-foreground">{incident.queueName}</p>
            <p className="mt-3 text-sm">{incident.detail}</p>
            <p className="mt-2 text-sm text-muted-foreground">{incident.impact}</p>
            <Link href={`/brokers/${incident.brokerId}`} className="mt-3 inline-block text-sm text-primary underline-offset-4 hover:underline">Open broker</Link>
            {incident.open ? (
              <div className="mt-4 grid gap-2">
                <Textarea
                  value={notes[incident.id] ?? ""}
                  onChange={(event) => setNotes((current) => ({ ...current, [incident.id]: event.target.value }))}
                  placeholder="Downstream ledger timed out. Authorizations are unaffected. Watching the next settlement window."
                  rows={3}
                />
                <Button onClick={() => void acknowledge(incident)}>Acknowledge</Button>
              </div>
            ) : (
              <p className="mt-3 text-sm text-muted-foreground">{incident.acknowledgement}</p>
            )}
          </li>
        ))}
      </ul>
    </div>
  )
}
