export type OrderStatus = 'NEW' | 'PAID' | 'SHIPPED' | 'CANCELLED'

export interface OrderItem {
  productId: number
  quantity: number
}

export interface CreateOrderRequest {
  items: OrderItem[]
  note?: string
}

export interface Order {
  id: number
  status: OrderStatus
  items: OrderItem[]
  total: number
  createdAt: string
}

export interface OrderSummary {
  id: number
  status: OrderStatus
}
