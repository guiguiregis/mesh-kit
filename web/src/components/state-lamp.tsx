const tone: Record<string, string> = {
  RUNNING: "bg-emerald-400",
  DEGRADED: "bg-amber-400",
  PROVISIONING: "bg-sky-400",
  DRAINING: "bg-sky-400",
  DELETING: "bg-sky-400",
  DRAINED: "bg-zinc-400",
  FAILED: "bg-red-400",
  ABSENT: "bg-zinc-500",
}

const label: Record<string, string> = {
  RUNNING: "Running",
  DEGRADED: "Degraded",
  PROVISIONING: "Placing",
  DRAINING: "Draining",
  DELETING: "Deleting",
  DRAINED: "Drained",
  FAILED: "Failed",
  ABSENT: "Removed",
}

export function StateLamp({ state }: { state: string }) {
  return (
    <span className="inline-flex items-center gap-2 text-xs">
      <span className={`size-2 rounded-full ${tone[state] ?? "bg-zinc-400"}`} />
      {label[state] ?? state}
    </span>
  )
}
