// Match String.strip() on the backend, including its treatment of nonbreaking spaces.
const SURROUNDING_WHITESPACE =
  /^[\u0009-\u000d\u001c-\u0020\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]+|[\u0009-\u000d\u001c-\u0020\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]+$/gu;
const LONE_SURROGATE = /[\ud800-\udfff]/u;
const EMAIL_LOCAL_PART = /^(?:"(?:[^"\\\r\n]|\\.)+"|[a-z0-9!#$%&'*+/=?^_\u0060{|}~\u0080-\u{10ffff}-]+(?:\.[a-z0-9!#$%&'*+/=?^_\u0060{|}~\u0080-\u{10ffff}-]+)*)$/iu;
const EMAIL_DOMAIN = /^(?:\[[^\s@]+\]|[\p{L}\p{N}](?:[\p{L}\p{N}\p{M}-]*[\p{L}\p{N}\p{M}])?(?:\.[\p{L}\p{N}](?:[\p{L}\p{N}\p{M}-]*[\p{L}\p{N}\p{M}])?)*)$/u;

function accountField(value: string, limit: number): boolean {
  return value.length > 0 && [...value].length <= limit &&
    !value.includes('\0') && !LONE_SURROGATE.test(value);
}

export function validEmail(value: string): boolean {
  const email = value.replace(SURROUNDING_WHITESPACE, '');
  const separator = email.lastIndexOf('@');
  return accountField(email, 254) && accountField(email.toLowerCase(), 254) &&
    separator > 0 && separator <= 64 &&
    EMAIL_LOCAL_PART.test(email.slice(0, separator)) && EMAIL_DOMAIN.test(email.slice(separator + 1));
}

export function validName(value: string): boolean {
  return accountField(value.replace(SURROUNDING_WHITESPACE, ''), 200);
}

export function validPassword(value: string, minimumLength: number): boolean {
  const length = [...value].length;
  return length >= minimumLength && length <= 128 && !LONE_SURROGATE.test(value);
}
