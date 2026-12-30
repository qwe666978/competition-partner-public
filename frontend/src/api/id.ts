/** BIGINT 编号以字符串传递，避免 JavaScript 数字精度不足时查到其他账号。 */
export const isId = (value: unknown): value is string =>
  typeof value === 'string' &&
  /^[1-9][0-9]{0,18}$/.test(value) &&
  BigInt(value) <= 9223372036854775807n
