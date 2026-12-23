import { Section } from "./section";
import { TextButton } from "./text-button";
import { readableKeys, useKeyCapture } from "./use-key-capture";

interface HotkeySectionProps {
  hotkey: string | null;
  onChange: (keys: string | null) => void;
}

export function HotkeySection({ hotkey, onChange }: HotkeySectionProps) {
  const { waiting, start } = useKeyCapture(onChange);
  const label = waiting
    ? "Нажми сочетание, Esc — отмена"
    : hotkey
      ? readableKeys(hotkey)
      : "Не задано";

  return (
    <Section
      title="Показать доску поверх окон"
      action={hotkey && !waiting && <TextButton onClick={() => onChange(null)}>Убрать</TextButton>}
    >
      <button
        type="button"
        data-waiting={waiting}
        onClick={start}
        className="h-12 w-full rounded-xl bg-raised px-4 text-left text-sm transition-colors data-[waiting=true]:text-amber data-[waiting=true]:ring-2 data-[waiting=true]:ring-amber"
      >
        {label}
      </button>
    </Section>
  );
}
