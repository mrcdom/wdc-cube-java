import { type ChannelCrypto, type ChannelKey, type KeyAgreement, defaultChannelCrypto } from "./ChannelCrypto"

/** How long a value waits for a handshake to complete before ciphering fails. */
export const KEY_TIMEOUT_MS = 15_000

/**
 * The security of the current connection: its handshake and the key it agreed on (protocol version 2,
 * docs/bridge-skeleton-protocol.md §6).
 *
 * Each connection starts with {@link startHandshake}, which forgets the previous connection's key; ciphering and
 * deciphering wait until {@link completeHandshake} derives the new one.
 */
export class DataSecurity {
  private agreement: KeyAgreement | null = null
  private key: ChannelKey | null = null
  private keyReady!: Promise<ChannelKey>
  private resolveKey!: (key: ChannelKey) => void

  constructor(private readonly crypto: ChannelCrypto = defaultChannelCrypto()) {
    this.resetKey()
  }

  private resetKey() {
    this.key = null
    this.keyReady = new Promise((resolve) => {
      this.resolveKey = resolve
    })
  }

  /** Starts a connection's handshake: a new ephemeral key pair, and its public key to send (Base64 SPKI). */
  async startHandshake(): Promise<string> {
    if (this.key) {
      this.resetKey()
    }
    const agreement = await this.crypto.newKeyAgreement()
    this.agreement = agreement
    return agreement.publicKey
  }

  /**
   * Derives the connection key from the host's answer. When a newer connection began its handshake while the key was
   * being derived, the key is for no connection: it is dropped, and the newer handshake's key is the one installed.
   *
   * @returns whether the key was installed
   */
  async completeHandshake(serverKey: string, sessionId: string): Promise<boolean> {
    const agreement = this.agreement
    if (!agreement) {
      throw new Error("No handshake in progress")
    }
    const key = await agreement.deriveKey(serverKey, sessionId)
    if (this.agreement !== agreement) {
      return false
    }
    this.agreement = null
    this.key = key
    this.resolveKey(key)
    return true
  }

  /** The connection key, waiting for the handshake in progress (or the next one) up to {@link KEY_TIMEOUT_MS}. */
  private async currentKey(): Promise<ChannelKey> {
    if (this.key) {
      return this.key
    }
    let timer: ReturnType<typeof setTimeout> | undefined
    const timeout = new Promise<never>((_, reject) => {
      timer = globalThis.setTimeout(
        () => reject(new Error("No secure session with the server: the key handshake did not complete")),
        KEY_TIMEOUT_MS,
      )
    })
    try {
      return await Promise.race([this.keyReady, timeout])
    } finally {
      globalThis.clearTimeout(timer)
    }
  }

  /** Ciphers a value with the connection key, waiting for the handshake if it is not done yet. */
  async b64Cipher(text: string) {
    return (await this.currentKey()).cipher(text)
  }

  /** Deciphers a value with the connection key; rejects one that does not authenticate. */
  async b64Decipher(value: string) {
    return (await this.currentKey()).decipher(value)
  }
}
