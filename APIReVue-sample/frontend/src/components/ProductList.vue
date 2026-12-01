<script setup lang="ts">
import { onMounted, ref } from 'vue'

// no ProductService yet — the component talks to the backend directly
const products = ref<{ id: number; name: string; price: number }[]>([])

onMounted(async () => {
  // public catalogue — /api/products itself needs a login since Spring Security is active
  const response = await fetch('/api/products/unauthenticated/catalog')
  products.value = await response.json()
})
</script>

<template>
  <section class="card">
    <h2>Products</h2>
    <ul>
      <li v-for="product in products" :key="product.id">{{ product.name }} — {{ product.price }} €</li>
    </ul>
  </section>
</template>
