import { BrokerView } from "@/components/broker-view"

export default async function BrokerPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params
  return <BrokerView id={id} />
}
