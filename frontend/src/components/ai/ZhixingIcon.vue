<script setup lang="ts">
defineProps<{ name: 'brand' | 'plus' | 'sales' | 'inventory' | 'purchase' | 'policy' | 'user' | 'chevron' | 'send' | 'stop' | 'menu' | 'trash' }>()
</script>

<template>
  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <template v-if="name === 'brand'">
      <path d="M12 21v-6.5C12 8.3 7.2 5.2 2 3.8v5.3c0 5 3.7 8.7 8.1 9" />
      <path d="M12 21v-6.5c0-6.2 4.8-9.3 10-10.7v5.3c0 5-3.7 8.7-8.1 9M5.1 8.2c2.7 2.2 4.4 4.1 6.9 7.3m6.9-7.3c-2.7 2.2-4.4 4.1-6.9 7.3" />
    </template>
    <path v-else-if="name === 'plus'" d="M12 4v16M4 12h16" />
    <path v-else-if="name === 'sales'" d="m2.5 17.5 6.2-6.2 3.5 3.5 7.7-8m-5-.1h5.2v5.2" />
    <path v-else-if="name === 'inventory'" d="m12 2.7 8.4 4.8v9l-8.4 4.8-8.4-4.8v-9L12 2.7Zm8.4 4.8L12 12.3 3.6 7.5M12 12.3v9" />
    <path v-else-if="name === 'purchase'" d="M5.1 8.5h13.8l1.6 12.2h-17L5.1 8.5Zm4.1 2.4V6a2.8 2.8 0 0 1 5.6 0v4.9" />
    <template v-else-if="name === 'policy'">
      <rect x="4.2" y="3" width="15.6" height="18" rx="2.4" />
      <path d="M8 8.3h8M8 12h8M8 15.7h4.3" />
    </template>
    <template v-else-if="name === 'user'">
      <circle cx="12" cy="8" r="3.6" />
      <path d="M4 21a8.2 8.2 0 0 1 16 0" />
    </template>
    <path v-else-if="name === 'chevron'" d="m6 9 6 6 6-6" />
    <path v-else-if="name === 'send'" d="M12 21V4m-6.8 6.8L12 4l6.8 6.8" />
    <rect v-else-if="name === 'stop'" x="7" y="7" width="10" height="10" rx="1.3" fill="currentColor" stroke="none" />
    <path v-else-if="name === 'menu'" d="M4 7h16M4 12h16M4 17h16" />
    <template v-else-if="name === 'trash'">
      <path d="M4 7h16M9.5 7V4.6h5V7M6.5 7l.9 12.4a1.6 1.6 0 0 0 1.6 1.5h6a1.6 1.6 0 0 0 1.6-1.5L17.5 7" />
      <path d="M10.4 11v6M13.6 11v6" />
    </template>
  </svg>
</template>
