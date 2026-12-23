import { useState } from "react";

import { Section } from "./section";

interface NameSectionProps {
  name: string;
  onChange: (name: string) => void;
}

export function NameSection({ name, onChange }: NameSectionProps) {
  const [draft, setDraft] = useState(name);
  const save = () => {
    const next = draft.trim();
    if (next && next !== name) onChange(next);
    else setDraft(name);
  };

  return (
    <Section title="Имя компа">
      <input
        value={draft}
        maxLength={40}
        aria-label="Имя компа"
        spellCheck={false}
        onChange={(event) => setDraft(event.target.value)}
        onBlur={save}
        onKeyDown={(event) => {
          if (event.key === "Enter") event.currentTarget.blur();
        }}
        className="h-12 w-full rounded-xl bg-raised px-4 text-sm select-text"
      />
      <p className="text-sm text-dim">Под этим именем он виден на телефоне. Там сменится само.</p>
    </Section>
  );
}
