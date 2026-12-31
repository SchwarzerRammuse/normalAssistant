<script setup>
import { dismissToast, toasts } from '../utils/toast.js'
</script>

<template>
  <div class="toast-host" aria-live="polite">
    <TransitionGroup name="toast">
      <div v-for="toast in toasts" :key="toast.id" class="toast" :class="`toast-${toast.type}`">
        <span class="toast-dot"></span>
        <span class="toast-text">{{ toast.message }}</span>
        <button class="toast-close" type="button" @click="dismissToast(toast.id)">×</button>
      </div>
    </TransitionGroup>
  </div>
</template>
