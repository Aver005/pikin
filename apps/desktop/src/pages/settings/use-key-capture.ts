import { useEffect, useEffectEvent, useState } from "react";

const MODIFIERS = new Set(["Control", "Alt", "Shift", "Meta"]);

/** Ждёт сочетание. Название клавиши берём по месту на клавиатуре, раскладка не важна. */
export function useKeyCapture(onKeys: (keys: string) => void) {
  const [waiting, setWaiting] = useState(false);

  const press = useEffectEvent((event: KeyboardEvent) => {
    event.preventDefault();
    if (event.key === "Escape") return setWaiting(false);
    if (MODIFIERS.has(event.key)) return;
    const held = [
      event.ctrlKey && "Ctrl",
      event.altKey && "Alt",
      event.shiftKey && "Shift",
      event.metaKey && "Super",
    ].filter(Boolean);
    if (held.length === 0) return;
    setWaiting(false);
    onKeys([...held, event.code].join("+"));
  });

  useEffect(() => {
    if (!waiting) return;
    addEventListener("keydown", press);
    return () => removeEventListener("keydown", press);
  }, [waiting]);

  return { waiting, start: () => setWaiting(true) };
}

const NAMES: Record<string, string> = { Super: "Win", Space: "Пробел" };

/** `Ctrl+Alt+KeyP` → «Ctrl + Alt + P» */
export const readableKeys = (keys: string) =>
  keys
    .split("+")
    .map((key) => NAMES[key] ?? key.replace(/^(?:Key|Digit)/, ""))
    .join(" + ");
