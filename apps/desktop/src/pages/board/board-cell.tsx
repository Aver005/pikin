import { FileIcon, PlayIcon } from "lucide-react";
import { useState } from "react";

import { thumbUrl, type BoardItem } from "@/shared/api";

interface BoardCellProps {
  item: BoardItem;
  note: string | null;
  onCopy: (id: string) => void;
}

export function BoardCell({ item, note, onCopy }: BoardCellProps) {
  const [noThumb, setNoThumb] = useState(false);

  return (
    <li className="animate-land">
      <button
        type="button"
        title={item.name}
        aria-label={`Скопировать ${item.name}`}
        onClick={() => onCopy(item.id)}
        className="group relative block aspect-square w-full overflow-hidden rounded-lg bg-raised"
      >
        {noThumb ? (
          <span className="grid h-full place-content-center justify-items-center gap-2 px-2 text-xs text-dim">
            <FileIcon className="size-6" />
            <span className="line-clamp-2 break-all">{item.name}</span>
          </span>
        ) : (
          <img
            src={thumbUrl(item.id)}
            alt=""
            draggable={false}
            onError={() => setNoThumb(true)}
            className="size-full object-cover transition-transform duration-300 ease-out-quick group-hover:scale-104"
          />
        )}
        {item.kind === "video" && (
          <PlayIcon className="absolute top-1.5 right-1.5 size-4 fill-white text-white drop-shadow-[0_1px_2px_black]" />
        )}
        <span
          aria-live="polite"
          data-shown={note !== null}
          className="absolute inset-x-0 bottom-0 bg-linear-to-t from-black/80 px-2 pt-5 pb-1.5 text-left text-xs font-semibold text-white opacity-0 transition-opacity duration-200 data-[shown=true]:opacity-100"
        >
          {note}
        </span>
      </button>
    </li>
  );
}
