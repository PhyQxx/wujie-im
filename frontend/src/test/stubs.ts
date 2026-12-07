import { defineComponent, h, ref } from 'vue'

// el-popover 行为替身：点击 reference 切换内容层，支持 disabled 与 hide()
export const ElPopoverStub = defineComponent({
  name: 'ElPopoverStub',
  props: { disabled: { type: Boolean, default: false } },
  setup(props, { slots, expose }) {
    const open = ref(false)
    expose({ hide: () => { open.value = false } })
    return () => h('div', { class: 'popover-stub' }, [
      h('div', { class: 'popover-ref', onClick: () => { if (!props.disabled) open.value = !open.value } }, slots.reference?.()),
      open.value ? h('div', { class: 'popover-content' }, slots.default?.()) : null
    ])
  }
})

export const ElTagStub = defineComponent({
  name: 'ElTagStub',
  setup(_, { slots }) {
    return () => h('span', { class: 'el-tag-stub' }, slots.default?.())
  }
})

export const ElButtonStub = defineComponent({
  name: 'ElButtonStub',
  props: { loading: { type: Boolean, default: false } },
  setup(props, { slots }) {
    return () => h('button', { class: 'el-button-stub', 'data-loading': String(props.loading) }, slots.default?.())
  }
})
