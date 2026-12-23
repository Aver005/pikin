import type { KeepDays } from "@/shared/api";
import { plural } from "@/shared/lib/plural";

import { Section } from "./section";

interface KeepSectionProps {
  keepDays: KeepDays;
  due: Record<string, number>;
  onChange: (days: KeepDays) => void;
}

const CHOICES: { days: KeepDays; label: string }[] = [
  { days: null, label: "Всегда" },
  { days: 1, label: "День" },
  { days: 7, label: "Неделю" },
  { days: 30, label: "Месяц" },
];

export function KeepSection({ keepDays, due, onChange }: KeepSectionProps) {
  const old = keepDays === null ? 0 : (due[keepDays] ?? 0);

  return (
    <Section title="Сколько хранить">
      <div
        role="radiogroup"
        aria-label="Сколько хранить"
        className="grid grid-cols-4 rounded-xl bg-raised p-1"
      >
        {CHOICES.map(({ days, label }) => (
          <label
            key={label}
            className="grid h-9 cursor-pointer place-items-center rounded-lg text-sm text-dim transition-colors hover:text-ink has-checked:bg-ink/13 has-checked:font-medium has-checked:text-ink has-focus-visible:outline-2 has-focus-visible:outline-amber"
          >
            <input
              type="radio"
              name="keep"
              className="sr-only"
              checked={keepDays === days}
              onChange={() => onChange(days)}
            />
            {label}
          </label>
        ))}
      </div>
      <p className="text-sm text-dim">
        {keepDays === null
          ? "Из папки ничего не удаляется."
          : "Потом файл уходит в корзину. Трогаю только присланное с телефона, а то, что ты правил, остаётся."}
      </p>
      {old > 0 && (
        <p className="text-sm text-amber">
          {plural(old, ["файл уже старше", "файла уже старше", "файлов уже старше"])}, уберу в
          течение минуты.
        </p>
      )}
    </Section>
  );
}
