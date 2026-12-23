import type { Party } from "@/links";

type Channel = ReadableStreamDefaultController<Uint8Array>;

const HEARTBEAT_MS = 25_000;
const text = new TextEncoder();
const keyOf = ({ link, side }: Party) => `${link}/${side}`;

/** Кто сейчас на связи. Комп держит открытый поток и узнаёт о посылке без опроса. */
export class Live {
  private readonly channels = new Map<string, Set<Channel>>();

  isOnline(party: Party) {
    return (this.channels.get(keyOf(party))?.size ?? 0) > 0;
  }

  notify(party: Party) {
    this.send(party, "event: inbox\ndata: {}\n\n");
  }

  open(party: Party, signal: AbortSignal): ReadableStream<Uint8Array> {
    const key = keyOf(party);
    let channel: Channel;
    let heartbeat: Timer;
    const close = () => {
      clearInterval(heartbeat);
      const open = this.channels.get(key);
      open?.delete(channel);
      if (open?.size === 0) this.channels.delete(key);
    };
    signal.addEventListener("abort", close, { once: true });
    return new ReadableStream<Uint8Array>({
      start: (controller) => {
        channel = controller;
        const open = this.channels.get(key) ?? new Set();
        this.channels.set(key, open.add(controller));
        // Сразу при входе: пока связи не было, могло что-то накопиться.
        controller.enqueue(text.encode("event: inbox\ndata: {}\n\n"));
        heartbeat = setInterval(() => this.send(party, ": тук\n\n"), HEARTBEAT_MS);
      },
      cancel: close,
    });
  }

  private send(party: Party, message: string) {
    for (const channel of this.channels.get(keyOf(party)) ?? []) {
      try {
        channel.enqueue(text.encode(message));
      } catch {
        // Поток закрылся между проверкой и записью, его уберёт `close`.
      }
    }
  }
}
