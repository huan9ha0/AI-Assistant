export const allRoles = [1, 2, 3, 4]

export function normalizeRoleId(roleId: string | number | undefined | null) {
  if (roleId === undefined || roleId === null || roleId === '') {
    return undefined
  }

  const normalizedRoleId = Number(roleId)
  return Number.isFinite(normalizedRoleId) ? normalizedRoleId : undefined
}

export function hasRole(allowedRoles: number[] | undefined, roleId: string | number | undefined | null) {
  if (!allowedRoles || allowedRoles.length === 0) {
    return true
  }

  const normalizedRoleId = normalizeRoleId(roleId)

  if (!normalizedRoleId) {
    return false
  }

  return allowedRoles.includes(normalizedRoleId)
}
