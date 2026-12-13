import type { Metadata } from "next"
import { IBM_Plex_Mono, IBM_Plex_Sans } from "next/font/google"
import { Toaster } from "@/components/ui/sonner"
import "./globals.css"
import { Shell } from "@/components/shell"

const sans = IBM_Plex_Sans({
  subsets: ["latin"],
  weight: ["400", "500", "600"],
  variable: "--font-plex-sans",
})

const mono = IBM_Plex_Mono({
  subsets: ["latin"],
  weight: ["400", "500"],
  variable: "--font-plex-mono",
})

export const metadata: Metadata = {
  title: "Meshline",
  description: "Operations console for the Northline Payments event mesh.",
}

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="en" className={`${sans.variable} ${mono.variable} ${sans.className} h-full antialiased`}>
      <body className="min-h-full bg-background text-foreground">
        <Shell>{children}</Shell>
        <Toaster />
      </body>
    </html>
  )
}
