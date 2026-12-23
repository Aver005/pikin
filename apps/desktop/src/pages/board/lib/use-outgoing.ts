import { useRef, useState } from "react";

import { commands, useAppEvent, type Outgoing } from "@/shared/api";
import { plural } from "@/shared/lib/plural";

export interface Flight {
  tone: "flying" | "done" | "failed";
  text: string;
}

const DONE_MS = 2600;
const FAILED_MS = 5000;

const describe = ({ stage, phone, count }: Outgoing): Flight => {
  switch (stage) {
    case "flying": {
      const what = count > 1 ? `${plural(count, ["файл", "файла", "файлов"])} → ` : "Летит на ";
      return { tone: "flying", text: `${what}${phone}` };
    }
    case "landed":
      return { tone: "done", text: `Уже на ${phone}` };
    case "stored":
      return { tone: "done", text: `Ждёт ${phone} на сервере` };
  }
};

/** Отправка на телефон: что бросили, что летит и чем кончилось. */
export function useOutgoing() {
  const [hovering, setHovering] = useState(false);
  const [flight, setFlight] = useState<Flight | null>(null);
  const timer = useRef<number>(undefined);

  const show = (next: Flight, ms?: number) => {
    clearTimeout(timer.current);
    setFlight(next);
    if (ms) timer.current = window.setTimeout(() => setFlight(null), ms);
  };
  const fail = (reason: unknown) =>
    show({ tone: "failed", text: `Не ушло: ${String(reason)}` }, FAILED_MS);

  useAppEvent("board-hover", setHovering);
  useAppEvent("outgoing-failed", fail);
  useAppEvent("outgoing", (event) => {
    const next = describe(event);
    show(next, next.tone === "done" ? DONE_MS : undefined);
  });

  return { hovering, flight, sendClipboard: () => void commands.sendClipboard().catch(fail) };
}
