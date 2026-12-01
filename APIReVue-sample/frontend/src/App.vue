<script setup lang="ts">
import { ref } from 'vue'
import LoginForm from './components/LoginForm.vue'
import UserList from './components/UserList.vue'
import ProductList from './components/ProductList.vue'
import OrderForm from './components/OrderForm.vue'

const user = ref<string | null>(null)
</script>

<template>
  <main>
    <h1>Shop</h1>
    <LoginForm v-if="!user" @logged-in="user = $event" />
    <template v-else>
      <p>Logged in as {{ user }}</p>
      <UserList />
      <ProductList />
      <OrderForm />
    </template>
  </main>
</template>

<style>
body { font-family: system-ui, sans-serif; margin: 2rem; }
.card { border: 1px solid #ddd; border-radius: 8px; padding: 1rem; margin-bottom: 1rem; max-width: 480px; }
.card input { display: block; margin-bottom: .5rem; }
.error { color: #c00; }
</style>
