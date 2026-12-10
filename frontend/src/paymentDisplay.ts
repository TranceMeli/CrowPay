export function euros(amount: string) {
  const [whole, cents = ''] = amount.split('.')
  return `€${BigInt(whole).toLocaleString('en-IE')}.${cents.padEnd(2, '0')}`
}

export function fundingSplit(amount: string, credit: string, balance: string | null) {
  function cents(value: string) {
    const [whole, fraction = ''] = value.split('.')
    return BigInt(whole) * 100n + BigInt(fraction.padEnd(2, '0'))
  }
  function decimal(value: bigint) {
    return `${value / 100n}.${String(value % 100n).padStart(2, '0')}`
  }
  const total = cents(amount)
  const available = cents(credit)
  const restricted = total < available ? total : available
  const personal = total - restricted
  const remaining = balance === null ? null : cents(balance) - personal
  return {
    credit: decimal(restricted), wallet: decimal(personal),
    remaining: remaining !== null && remaining >= 0n ? decimal(remaining) : null,
    insufficient: remaining !== null && remaining < 0n,
  }
}

export type PaymentReceipt = {
  title: string
  counterparty: string
  source: string
  reference: string
}
