import type { BoardItem } from "@/shared/api";

import { CellFace } from "./cell-face";

interface BoardCellProps {
  item: BoardItem;
  note: string | null;
  onCopy: (id: string) => void;
  onOpen: (id: string) => void;
}

export function BoardCell({ item, note, onCopy, onOpen }: BoardCellProps) {
  return (
    <li className="animate-land">
      <button
        type="button"
        title={`${item.name}\nЩелчок копирует, двойной открывает`}
        aria-label={`Скопировать ${item.name}`}
        onClick={() => onCopy(item.id)}
        onDoubleClick={() => onOpen(item.id)}
        className="group relative block aspect-square w-full overflow-hidden rounded-lg bg-raised"
      >
        <CellFace item={item} />
        <span
          aria-live="polite"
          data-shown={note !== null}
          className="absolute inset-x-0 bottom-0 bg-linear-to-t from-black/85 via-black/60 px-2 pt-6 pb-1.5 text-left text-xs font-semibold text-white opacity-0 transition-opacity duration-200 data-[shown=true]:opacity-100"
        >
          {note}
        </span>
      </button>
    </li>
  );
}
