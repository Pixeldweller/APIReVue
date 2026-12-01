<script setup lang="ts">
import { ref } from 'vue'
import OrderService from '../services/OrderService'
import type { Order } from '../models/Order'

const order = ref<Order | null>(null)

async function orderKeyboard() {
  order.value = await OrderService.create({ items: [{ productId: 1, quantity: 1 }] })
}
</script>

<template>
  <section class="card">
    <h2>Orders</h2>
    <button @click="orderKeyboard">Order a keyboard</button>
    <p v-if="order">Order #{{ order.id }}: {{ order.status }}, total {{ order.total }} €</p>
  </section>
</template>
