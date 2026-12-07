export function formatIdentityNumber(value: string): string {
  return value.length < 6 ? value : `${value.slice(0, 6)}-${value.slice(6, 7)}${'*'.repeat(Math.max(0, value.length - 7))}`;
}

export function formatSignupPhone(value: string): string {
  if (value.length <= 3) return value;
  if (value.length <= 7) return `${value.slice(0, 3)}-${value.slice(3)}`;
  const middleEnd = value.length === 10 ? 6 : 7;
  return `${value.slice(0, 3)}-${value.slice(3, middleEnd)}-${value.slice(middleEnd)}`;
}

