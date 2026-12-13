"use client"

import Link from "next/link"
import { usePathname } from "next/navigation"
import type { ReactNode } from "react"

const links = [
  { href: "/", label: "Mesh" },
  { href: "/operations", label: "Operations" },
  { href: "/incidents", label: "Incidents" },
]

export function Shell({ children }: { children: ReactNode }) {
  const path = usePathname()
  return (
    <div className="min-h-screen md:grid md:grid-cols-[220px_1fr]">
      <aside className="border-b border-border md:min-h-screen md:border-r md:border-b-0">
        <div className="flex items-center justify-between gap-4 px-4 py-4 md:block md:px-5 md:py-6">
          <div>
            <p className="mono text-[11px] tracking-[0.18em] text-primary uppercase">Meshline</p>
            <p className="mt-1 text-sm text-muted-foreground">Northline Payments</p>
          </div>
          <nav className="flex gap-1 md:mt-8 md:flex-col">
            {links.map((link) => {
              const active = link.href === "/" ? path === "/" : path.startsWith(link.href)
              return (
                <Link
                  key={link.href}
                  href={link.href}
                  className={`rounded-md px-3 py-1.5 text-sm ${active ? "bg-accent text-foreground" : "text-muted-foreground hover:bg-muted hover:text-foreground"}`}
                >
                  {link.label}
                </Link>
              )
            })}
          </nav>
        </div>
      </aside>
      <main className="px-4 py-6 md:px-8 md:py-8">{children}</main>
    </div>
  )
}
