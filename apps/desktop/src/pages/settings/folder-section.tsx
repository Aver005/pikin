import type { Settings } from "@/shared/api";
import { formatBytes } from "@/shared/lib/format-bytes";
import { plural } from "@/shared/lib/plural";

import { Section } from "./section";
import { TextButton } from "./text-button";

interface FolderSectionProps {
  settings: Settings;
  busy: boolean;
  fault: string | null;
  onChoose: () => void;
  onGather: () => void;
}

export function FolderSection({ settings, busy, fault, onChoose, onGather }: FolderSectionProps) {
  const { folder, missingFolder, leftBehind } = settings;

  return (
    <Section title="Куда складывать">
      <div className="flex items-center gap-3 rounded-xl bg-raised py-2.5 pr-2.5 pl-4">
        <p className="min-w-0 flex-1 truncate text-sm select-text" title={folder}>
          {folder}
        </p>
        <button
          type="button"
          disabled={busy}
          onClick={onChoose}
          className="h-9 rounded-lg bg-amber px-4 text-sm font-semibold text-on-amber transition-opacity disabled:opacity-50"
        >
          Изменить
        </button>
      </div>
      {missingFolder && (
        <p className="text-sm text-amber">
          {missingFolder} недоступна, поэтому пока складываю сюда.
        </p>
      )}
      {leftBehind.count > 0 && (
        <p className="text-sm text-dim">
          В прежней папке: {plural(leftBehind.count, ["файл", "файла", "файлов"])},{" "}
          {formatBytes(leftBehind.bytes)}.{" "}
          <TextButton disabled={busy} onClick={onGather}>
            {busy ? "Переношу…" : "Перенести сюда"}
          </TextButton>
        </p>
      )}
      {fault && <p className="text-sm text-amber">Не получилось: {fault}</p>}
    </Section>
  );
}
