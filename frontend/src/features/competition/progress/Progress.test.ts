import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import EventProgressNotice from './EventProgressNotice.vue'
import TimeSourceFields from '../drafts/TimeSourceFields.vue'
import { emptyContent, cleanContent } from '../drafts/validation'

describe('source-recorded competition progress', () => {
  it.each([
    [undefined, '未记录／待核实'],
    ['UNREPORTED', '未记录／待核实'],
    ['SCHEDULED', '未开始（来源记录）'],
    ['ONGOING', '进行中（来源记录）'],
    ['ENDED', '已结束（来源记录）'],
    ['CANCELLED', '已取消（来源记录）'],
  ])('renders %s without inferring a different state', (value, label) => {
    const wrapper = mount(EventProgressNotice, { props: { value } })
    expect(wrapper.text()).toContain(label!)
  })
  it('warns cancellation does not make original registration dates actionable', () => {
    const wrapper = mount(EventProgressNotice, { props: { value: 'CANCELLED' } })
    expect(wrapper.text()).toContain('原报名时间不能作为继续参赛或报名的依据')
  })
  it('does not turn an ended record into a personal award claim', () => {
    expect(mount(EventProgressNotice, { props: { value: 'ENDED' } }).text()).toContain(
      '不代表站内用户已参赛或获奖',
    )
  })
  it('preserves explicit selection and clearing through draft serialization', async () => {
    const content = emptyContent()
    const wrapper = mount(TimeSourceFields, {
      props: {
        modelValue: content,
        disabled: false,
        announcementHost: null,
        registrationHost: null,
      },
    })
    await wrapper.get('#draft-event-progress').setValue('CANCELLED')
    expect(cleanContent(content).eventProgress).toBe('CANCELLED')
    await wrapper.get('#draft-event-progress').setValue('UNREPORTED')
    expect(cleanContent(content).eventProgress).toBe('UNREPORTED')
  })
})
