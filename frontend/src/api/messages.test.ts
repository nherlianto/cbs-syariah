import { expect, test } from 'vitest'
import { ApiError } from './client.ts'
import { messageFor } from './messages.ts'

test.each([
  [0, /tidak dapat dihubungi/],
  [400, /tidak sesuai/],
  [403, /tidak memiliki akses/],
  [500, /sedang bermasalah/],
  [503, /sedang bermasalah/],
])('a failure without a code (%i) has its own plain text', (status, text) => {
  expect(messageFor(new ApiError(status))).toMatch(text)
})

test('an unknown code falls back to the status', () => {
  expect(messageFor(new ApiError(500, { code: 'BARU' }))).toMatch(/sedang bermasalah/)
})

test('an error of our own does not show its text', () => {
  expect(messageFor(new TypeError('x is undefined'))).not.toContain('undefined')
})
