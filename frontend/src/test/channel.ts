let channels: FakeChannel[] = []

/** Delivers to the other channels of the same name at once, as another tab would hear it. */
export class FakeChannel {
  onmessage: ((event: { data: unknown }) => void) | null = null
  name: string
  constructor(name: string) {
    this.name = name
    channels.push(this)
  }
  postMessage(data: unknown) {
    for (const other of channels) if (other !== this && other.name === this.name) other.onmessage?.({ data })
  }
  close() {
    channels = channels.filter((other) => other !== this)
  }
}

export const resetChannels = () => {
  channels = []
}
