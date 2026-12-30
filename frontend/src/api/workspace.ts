import { http } from './http'
/** 后端只传业务对象，页面无需重复解包。 */
export const readData = async <T>(path: string, params?: Record<string, unknown>) =>
  (await http.get<{ data: T }>(path, { params })).data.data
export const writeData = async <T>(path: string, body: unknown) =>
  (await http.post<{ data: T }>(path, body)).data.data
export const displayTime = (date: string) =>
  new Date(date).toLocaleString('zh-CN', { hour12: false })
