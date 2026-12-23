import { useState } from "react";

import type { Settings } from "@/shared/api";

import { Section } from "./section";
import { TextButton } from "./text-button";

interface RelaySectionProps {
  relay: Settings["relay"];
  busy: boolean;
  onChange: (relay: { url: string; key: string } | null) => void;
}

const STATUS = { off: "", connecting: "Подключаюсь…", online: "На связи", failed: "" };
const FIELD = "h-11 w-full rounded-xl bg-raised px-4 text-sm select-text placeholder:text-dim";

/** Свой сервер: через него файлы ходят, когда телефон не дома или комп выключен. */
export function RelaySection({ relay, busy, onChange }: RelaySectionProps) {
  const [draft, setDraft] = useState({ url: "", key: "" });

  if (relay.url) {
    return (
      <Section
        title="Когда телефон не дома"
        action={<TextButton onClick={() => onChange(null)}>Отключить</TextButton>}
      >
        <div className="flex h-12 items-center gap-3 rounded-xl bg-raised px-4 text-sm">
          <i
            data-status={relay.status}
            className="size-2 shrink-0 rounded-full bg-dim data-[status=failed]:bg-amber data-[status=online]:bg-done"
          />
          <span className="min-w-0 flex-1 truncate">{relay.url.replace("https://", "")}</span>
          <span className="truncate text-dim">{relay.fault ?? STATUS[relay.status]}</span>
        </div>
      </Section>
    );
  }

  return (
    <Section title="Когда телефон не дома">
      <form
        className="space-y-2"
        onSubmit={(event) => {
          event.preventDefault();
          onChange(draft);
        }}
      >
        <input
          required
          value={draft.url}
          placeholder="Адрес своего сервера"
          aria-label="Адрес своего сервера"
          spellCheck={false}
          onChange={(event) => setDraft({ ...draft, url: event.target.value })}
          className={FIELD}
        />
        <div className="flex gap-2">
          <input
            required
            type="password"
            value={draft.key}
            placeholder="Ключ доступа"
            aria-label="Ключ доступа"
            onChange={(event) => setDraft({ ...draft, key: event.target.value })}
            className={FIELD}
          />
          <button
            disabled={busy}
            className="h-11 rounded-xl bg-amber px-4 text-sm font-semibold text-on-amber disabled:opacity-50"
          >
            {busy ? "Проверяю" : "Подключить"}
          </button>
        </div>
      </form>
      <p className="text-sm text-dim">Файлы шифруются до отправки, прочитать их сервер не может.</p>
    </Section>
  );
}
