import { defineStore } from 'pinia'
import { computed, ref, shallowRef } from 'vue'
import { stickerApi, type StickerAvailability, type StickerLibrary } from '@/api/sticker'

export const useStickerStore = defineStore('sticker', () => {
  const availability = shallowRef<StickerAvailability>()
  const canManageStickers = computed(() => !!availability.value?.enabled && !!availability.value.moderation?.permissions?.length)
  const library = shallowRef<StickerLibrary>()
  const activePack = ref<number>()
  const change = ref(0)
  let session = 0
  let request = 0
  let pending: Promise<void> | null = null

  async function check() {
    const generation = session
    const value = await stickerApi.available()
    if (session === generation) availability.value = value
    return value
  }
  async function refresh(force = false) {
    if (pending && !force) return pending
    const generation = session
    const id = ++request
    const response = stickerApi.library().then(value => {
      if (session === generation && id === request) library.value = value
    })
    pending = response
    try { await response } finally { if (pending === response) pending = null }
  }
  async function changed() {
    change.value++
    await refresh(true)
  }
  function clear() {
    session++
    availability.value = undefined
    library.value = undefined
    activePack.value = undefined
    pending = null
  }
  return { availability, canManageStickers, library, activePack, change, check, refresh, changed, clear }
})
