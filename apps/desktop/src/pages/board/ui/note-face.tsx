import { LinkIcon } from "lucide-react";
import type { ReactNode } from "react";

import type { BoardItem } from "@/shared/api";

import { noteStyle, type NoteStyle } from "../lib/note-style";

interface NoteFaceProps {
  item: BoardItem;
}

const clock = new Intl.DateTimeFormat("ru", { hour: "numeric", minute: "2-digit" });

/** Текст во всю ширину доски: читается сразу, а не угадывается в квадратике. */
export function NoteFace({ item }: NoteFaceProps) {
  return (
    <span className="block px-3.5 py-3 text-left">
      {face(noteStyle(item.text ?? ""))}
      <time className="mt-1.5 block text-[11px] text-dim tabular-nums">
        {clock.format(item.receivedAt)}
      </time>
    </span>
  );
}

function face(style: NoteStyle): ReactNode {
  switch (style.look) {
    case "link":
      return (
        <>
          <span className="flex items-center gap-2 pr-6 text-[15px] font-semibold">
            <LinkIcon className="size-3.5 shrink-0 text-amber" />
            <span className="truncate">{style.host}</span>
          </span>
          {style.rest && (
            <span className="mt-0.5 line-clamp-2 text-xs break-all text-dim">{style.rest}</span>
          )}
        </>
      );
    case "short":
      return (
        <span className="block pr-6 text-xl leading-snug font-semibold tracking-tight break-words">
          {style.text}
        </span>
      );
    case "code":
      return (
        <span className="line-clamp-8 font-mono text-[11.5px] leading-relaxed break-all whitespace-pre-wrap">
          {style.text}
        </span>
      );
    case "titled":
      return (
        <>
          <span className="block pr-6 text-[15px] leading-snug font-semibold break-words">
            {style.title}
          </span>
          <span className="mt-1 line-clamp-5 text-[13px] leading-normal break-words whitespace-pre-line text-ink/80">
            {style.body}
          </span>
        </>
      );
    case "plain":
      return (
        <span className="line-clamp-6 pr-6 text-[13.5px] leading-normal break-words whitespace-pre-line">
          {style.text}
        </span>
      );
  }
}
