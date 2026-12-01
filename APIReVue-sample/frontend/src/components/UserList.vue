<script setup lang="ts">
import { onMounted, ref } from 'vue'
import UserApi from '../services/UserApi'
import type { User } from '../models/User'

const users = ref<User[]>([])

onMounted(async () => {
  users.value = await UserApi.findAll()
})
</script>

<template>
  <section class="card">
    <h2>Users</h2>
    <ul>
      <li v-for="user in users" :key="user.id">{{ user.username }} — {{ user.email }}</li>
    </ul>
  </section>
</template>
