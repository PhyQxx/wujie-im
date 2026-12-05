<template>
  <img v-if="src && failedSrc !== src" :src="src" alt="" class="avatar-image" @error="onError" />
  <slot v-else />
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'

const props = defineProps<{ src?: string | null }>()
const failedSrc = ref<string>()
watch(() => props.src, () => { failedSrc.value = undefined })

function onError(event: Event) {
  failedSrc.value = (event.currentTarget as HTMLImageElement).getAttribute('src') ?? undefined
}
</script>

<style scoped>
.avatar-image {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
  border-radius: inherit;
}
</style>
