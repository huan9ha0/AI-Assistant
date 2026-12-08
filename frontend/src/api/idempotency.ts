/** 生成单次业务提交的幂等键。 */
export function createIdempotencyKey(): string {
  return crypto.randomUUID()
}
