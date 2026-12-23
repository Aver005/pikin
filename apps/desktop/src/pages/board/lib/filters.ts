import { FilesIcon, ImageIcon, LayoutGridIcon, TypeIcon, type LucideIcon } from "lucide-react";

import type { BoardItem } from "@/shared/api";

export type FilterId = "all" | "media" | "text" | "files";

export interface Filter {
  id: FilterId;
  label: string;
  /** Что сказать, когда под фильтром пусто. */
  empty: string;
  icon: LucideIcon;
  fits: (item: BoardItem) => boolean;
}

const ALL: Filter = {
  id: "all",
  label: "Всё",
  empty: "Здесь пока пусто",
  icon: LayoutGridIcon,
  fits: () => true,
};

const KINDS: Filter[] = [
  {
    id: "media",
    label: "Фото и видео",
    empty: "Фото пока нет",
    icon: ImageIcon,
    fits: ({ kind }) => kind === "image" || kind === "video",
  },
  {
    id: "text",
    label: "Текст",
    empty: "Текста пока нет",
    icon: TypeIcon,
    fits: ({ kind }) => kind === "note",
  },
  {
    id: "files",
    label: "Файлы",
    empty: "Файлов пока нет",
    icon: FilesIcon,
    fits: ({ kind }) => kind === "file",
  },
];

export const filterById = (id: FilterId): Filter => KINDS.find((kind) => kind.id === id) ?? ALL;

/** «Всё» и виды, которые сейчас есть. Когда вид один, выбирать не из чего. */
export function usefulFilters(items: BoardItem[], active: FilterId): Filter[] {
  const kinds = KINDS.filter(({ id, fits }) => id === active || items.some(fits));
  return kinds.length > 1 || active !== "all" ? [ALL, ...kinds] : [];
}
