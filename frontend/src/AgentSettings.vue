<script setup lang="ts">
import ProviderSettings from './features/settings/ProviderSettings.vue'
</script>
<template>
  <section class="kit-settings">
    <h1>智能体设置</h1>
    <ProviderSettings />
  </section>
</template>
<style scoped>
.kit-settings{max-width:1120px;margin:auto;padding:clamp(14px,4vw,44px);display:grid;gap:24px}
.kit-settings>*{min-width:0}
</style>
