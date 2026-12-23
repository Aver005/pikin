import { PinIcon } from "lucide-react";
import type { DragEvent } from "react";

import type { BoardItem } from "@/shared/api";

import { CellFace } from "./cell-face";

interface BoardCellProps {
  item: BoardItem;
  note: string | null;
  onCopy: (id: string) => void;
  onOpen: (id: string) => void;
  onPin: (id: string) => void;
  onDrag: (id: string) => void;
}

export function BoardCell({ item, note, onCopy, onOpen, onPin, onDrag }: BoardCellProps) {
  const wide = item.kind === "note";
  const drag = (event: DragEvent) => {
    // Браузер потащил бы картинку-превью. Настоящий файл отдаёт Windows.
    event.preventDefault();
    onDrag(item.id);
  };

  return (
    <li data-wide={wide} className="group relative animate-land data-[wide=true]:col-span-full">
      <button
        type="button"
        draggable
        title={`${item.name}\nЩелчок копирует, двойной открывает, можно тащить`}
        aria-label={`Скопировать ${item.name}`}
        onClick={() => onCopy(item.id)}
        onDoubleClick={() => onOpen(item.id)}
        onDragStart={drag}
        data-wide={wide}
        className="relative block w-full overflow-hidden rounded-lg bg-raised data-[wide=false]:aspect-square"
      >
        <CellFace item={item} />
        <span
          aria-live="polite"
          data-shown={note !== null}
          className="absolute inset-x-0 bottom-0 bg-linear-to-t from-black/90 via-black/70 px-2.5 pt-6 pb-1.5 text-left text-xs font-semibold text-white opacity-0 transition-opacity duration-200 data-[shown=true]:opacity-100"
        >
          {note}
        </span>
      </button>
      <button
        type="button"
        aria-pressed={item.pinned}
        aria-label={item.pinned ? "Открепить" : "Закрепить"}
        title={item.pinned ? "Открепить" : "Закрепить"}
        onClick={() => onPin(item.id)}
        className="absolute top-1 right-1 grid size-7 place-items-center rounded-full bg-black/55 text-white opacity-0 transition-opacity duration-150 group-hover:opacity-100 focus-visible:opacity-100 aria-pressed:text-amber aria-pressed:opacity-100"
      >
        <PinIcon className="size-3.5 in-aria-pressed:fill-current" />
      </button>
    </li>
  );
}
