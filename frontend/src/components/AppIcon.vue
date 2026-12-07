<template>
  <svg xmlns="http://www.w3.org/2000/svg" :width="size" :height="size" viewBox="0 0 24 24" aria-hidden="true" v-html="shapes"></svg>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { iconShapes, type IconName } from './appIcons'

const props = withDefaults(defineProps<{ name: IconName; size?: number | string }>(), { size: 18 })
const shapes = computed(() => iconShapes[props.name].join(''))
</script>
