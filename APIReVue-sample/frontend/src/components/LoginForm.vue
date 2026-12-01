<script setup lang="ts">
import { ref } from 'vue'
import AuthService from '../services/AuthService'

const emit = defineEmits<{ loggedIn: [username: string] }>()
const username = ref('admin')
const password = ref('secret')
const error = ref('')

async function submit() {
  error.value = ''
  try {
    const response = await AuthService.login({ username: username.value, password: password.value })
    emit('loggedIn', response.username)
  } catch {
    error.value = 'Login failed'
  }
}
</script>

<template>
  <form class="card" @submit.prevent="submit">
    <h2>Login</h2>
    <input v-model="username" placeholder="Username" />
    <input v-model="password" type="password" placeholder="Password" />
    <button type="submit">Login</button>
    <p v-if="error" class="error">{{ error }}</p>
  </form>
</template>
