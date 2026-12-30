const minCharacters = 6
const maxUtf8Bytes = 72
export const passwordMinimum = `至少 ${minCharacters} 个字符`
export const passwordHint = `${passwordMinimum}，可用纯数字、纯字母、纯符号或任意组合。最多 ${maxUtf8Bytes} 个 UTF-8 字节。`

export function passwordError(password: string): string {
  if ([...password].length < minCharacters) return `密码${passwordMinimum}。`
  if (!password.trim()) return '密码不能全为空白。'
  if (new TextEncoder().encode(password).length > maxUtf8Bytes)
    return `密码不能超过 ${maxUtf8Bytes} 个 UTF-8 字节，中文通常占 3 个字节。`
  return ''
}

export function emailError(email: string): string {
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) && email.length <= 254
    ? ''
    : '请输入有效邮箱地址。'
}
