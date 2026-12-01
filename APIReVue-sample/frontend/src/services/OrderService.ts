import api from '../api/http'
import type { CreateOrderRequest, Order, OrderSummary } from '../models/Order'

export const OrderService = {
  async create(body: CreateOrderRequest): Promise<Order> {
    const { data } = await api.post<Order>('/orders', body)
    return data
  },

  // backend returns OrderDto, not a summary
  async findById(id: number): Promise<OrderSummary> {
    const { data } = await api.get<OrderSummary>(`/orders/${id}`)
    return data
  },

  // there is no such endpoint in OrderController
  async cancel(id: number): Promise<void> {
    await api.post(`/orders/${id}/cancel`)
  },
}

export default OrderService
