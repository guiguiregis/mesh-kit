"use client"

import Link from "next/link"
import { useEffect, useState } from "react"
import { Button } from "@/components/ui/button"
import { api } from "@/lib/api"
import type { Operation, Page } from "@/lib/types"

export function OperationsView() {
  const [page, setPage] = useState<Page<Operation> | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [token, setToken] = useState<string | null>(null)
  const [previous, setPrevious] = useState<(string | null)[]>([])

  async function load(pageToken: string | null) {
    try {
      const query = pageToken ? `?pageSize=8&pageToken=${encodeURIComponent(pageToken)}` : "?pageSize=8"
      const result = await api<Page<Operation>>(`/api/v1/operations${query}`)
      setPage(result.body)
      setError(null)
    } catch (err) {
      setError(err instanceof Error ? err.message : "Operations could not be loaded.")
    }
  }

  useEffect(() => {
    void load(token)
    const id = setInterval(() => void load(token), 1500)
    return () => clearInterval(id)
  }, [token])

  return (
    <div className="mx-auto max-w-4xl">
      <h1 className="text-3xl font-medium tracking-tight">Operations</h1>
      <p className="mt-2 text-sm text-muted-foreground">
        Provision, drain, delete, and repair are long-running. The agent moves each one from accepted, to allocating, to configuring, then ready.
      </p>
      {error && (
        <div className="mt-6 text-sm">
          <p>{error}</p>
          <Button className="mt-3" variant="outline" onClick={() => void load(token)}>Retry</Button>
        </div>
      )}
      {!page && !error && <p className="mt-6 text-sm text-muted-foreground">Loading operations…</p>}
      {page && page.items.length === 0 && <p className="mt-6 text-sm text-muted-foreground">No operations yet.</p>}
      <ul className="mt-6 grid gap-3">
        {page?.items.map((operation) => (
          <li key={operation.id} className="rounded-lg border border-border bg-card px-4 py-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <Link href={`/brokers/${operation.brokerId}`} className="text-sm font-medium hover:underline">{operation.kind}</Link>
              <span className="mono text-xs text-muted-foreground">{operation.status}</span>
            </div>
            <div className="mt-2 h-1.5 overflow-hidden rounded-full bg-muted">
              <div className="h-full bg-primary" style={{ width: `${operation.progress}%` }} />
            </div>
            <p className="mono mt-2 text-xs text-muted-foreground">{operation.phase} · {operation.progress}%</p>
            {operation.error && <p className="mt-1 text-sm text-destructive">{operation.error}</p>}
          </li>
        ))}
      </ul>
      <div className="mt-4 flex gap-2">
        <Button
          variant="outline"
          disabled={previous.length === 0}
          onClick={() => {
            const stack = [...previous]
            const prior = stack.pop() ?? null
            setPrevious(stack)
            setToken(prior)
          }}
        >
          Previous
        </Button>
        <Button
          variant="outline"
          disabled={!page?.nextPageToken}
          onClick={() => {
            if (!page?.nextPageToken) return
            setPrevious((stack) => [...stack, token])
            setToken(page.nextPageToken)
          }}
        >
          Next
        </Button>
      </div>
    </div>
  )
}
