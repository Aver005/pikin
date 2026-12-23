import { SmartphoneIcon } from "lucide-react";

import type { Settings } from "@/shared/api";

import { Section } from "./section";
import { TextButton } from "./text-button";

interface PhonesSectionProps {
  phones: Settings["phones"];
  onAdd: () => void;
  onForget: (id: string) => void;
}

export function PhonesSection({ phones, onAdd, onForget }: PhonesSectionProps) {
  return (
    <Section title="Телефоны" action={<TextButton onClick={onAdd}>Подключить</TextButton>}>
      {phones.length === 0 && <p className="text-sm text-dim">Пока ни одного.</p>}
      <ul className="space-y-1.5">
        {phones.map((phone) => (
          <li
            key={phone.id}
            className="group flex h-12 items-center gap-3 rounded-xl bg-raised px-4 text-sm"
          >
            <SmartphoneIcon className="size-4.5 text-dim" />
            <span className="min-w-0 flex-1 truncate">{phone.name}</span>
            <span className="opacity-0 transition-opacity group-focus-within:opacity-100 group-hover:opacity-100">
              <TextButton onClick={() => onForget(phone.id)}>Отключить</TextButton>
            </span>
          </li>
        ))}
      </ul>
    </Section>
  );
}
