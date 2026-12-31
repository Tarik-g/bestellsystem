import type { QueueState } from './liveOrders'

export function Connection({ status }: { status: QueueState['status'] }) {
  return (
    <span className={'connection ' + status} role="status">
      {status === 'live'
        ? 'Live verbunden'
        : status === 'offline'
          ? 'Verbindung unterbrochen'
          : 'Verbindung wird aufgebaut …'}
    </span>
  )
}

export function OrderList({ orders, status }: QueueState) {
  return (
    <section className="queue" aria-label="Offene Bestellungen">
      {status === 'offline' && <p>Neuer Versuch läuft automatisch.</p>}
      {orders?.length === 0 && <p>Keine offenen Bestellungen</p>}
      {orders?.map((order) => (
        <div className="order" key={order.id}>
          <strong>{order.orderNumber}</strong>
          <div>
            {order.items.map((item, index) => (
              <div key={index}>
                {item.quantity} × {item.name}
              </div>
            ))}
          </div>
          <time dateTime={order.createdAt}>
            {new Date(order.createdAt).toLocaleTimeString('de-DE', {
              hour: '2-digit',
              minute: '2-digit',
            })}
          </time>
        </div>
      ))}
    </section>
  )
}
