import { PlayIcon } from "lucide-react";
import { useState } from "react";

import { thumbUrl, type BoardItem } from "@/shared/api";
import { fileType } from "@/shared/lib/file-type";
import { formatBytes } from "@/shared/lib/format-bytes";

interface CellFaceProps {
  item: BoardItem;
}

/** Лицо карточки: снимок, текст заметки или знак файла. */
export function CellFace({ item }: CellFaceProps) {
  const [noThumb, setNoThumb] = useState(false);

  if (item.kind === "note") return <NoteFace text={item.text ?? ""} />;
  if (item.kind === "file" || noThumb) return <FileFace item={item} />;
  return (
    <>
      <img
        src={thumbUrl(item.id)}
        alt=""
        draggable={false}
        onError={() => setNoThumb(true)}
        className="size-full object-cover transition-transform duration-300 ease-out-quick group-hover:scale-104"
      />
      {item.kind === "video" && (
        <PlayIcon className="absolute top-1.5 right-1.5 size-4 fill-white text-white drop-shadow-[0_1px_2px_black]" />
      )}
    </>
  );
}

function NoteFace({ text }: { text: string }) {
  return (
    <span className="block h-full bg-ink p-2.5 text-left text-[11px] leading-[1.35] text-ground">
      <span className="line-clamp-7 break-words whitespace-pre-line">{text}</span>
    </span>
  );
}

function FileFace({ item }: CellFaceProps) {
  const { label, color } = fileType(item.name);
  return (
    <span className="flex h-full flex-col justify-between p-2.5 text-left">
      <span
        className="grid h-10 w-9 place-items-end rounded-md rounded-tr-2xl px-1 pb-0.5 text-[10px] font-bold text-ground"
        style={{ backgroundColor: color }}
      >
        <span className="w-full text-center">{label}</span>
      </span>
      <span>
        <span className="line-clamp-2 text-[11px] leading-tight font-medium break-all">
          {item.name}
        </span>
        <span className="mt-0.5 block text-[10px] text-dim">{formatBytes(item.size)}</span>
      </span>
    </span>
  );
}
