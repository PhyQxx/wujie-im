<template>
  <div class="reaction-bar" role="group" aria-label="添加回应">
    <button v-for="emoji in EMOJIS" :key="emoji" type="button" class="reaction-emoji"
      :aria-label="`回应 ${emoji}`" @click="$emit('toggle', emoji)">{{ emoji }}</button>
  </div>
</template>

<script setup lang="ts">
defineEmits<{ toggle: [emoji: string] }>()

const EMOJIS = ['👍', '❤️', '😂', '🎉', '😮', '😢'] as const
</script>

<style scoped>
.reaction-bar { display: flex; gap: 2px; }
.reaction-emoji {
  width: 34px; height: 34px; border: none; background: transparent;
  border-radius: 8px; font-size: 18px; cursor: pointer; line-height: 1;
  transition: background 0.15s, transform 0.15s;
}
.reaction-emoji:hover { background: var(--surface-3, #F3F4F6); transform: scale(1.15); }
</style>
