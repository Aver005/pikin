import { useCallback, useEffect, useRef, useState } from "react";

import { commands, useAppEvent, type BoardItem } from "@/shared/api";

interface Note {
  id: string;
  text: string;
}

const NOTE_MS = { arrived: 2600, copied: 1200 };

export function useBoard() {
  const [items, setItems] = useState<BoardItem[]>([]);
  const [note, setNote] = useState<Note | null>(null);
  const timer = useRef<number>(undefined);

  const refresh = useCallback(() => void commands.boardItems().then(setItems), []);
  useEffect(refresh, [refresh]);
  useAppEvent("board-changed", refresh);

  const show = (id: string, text: string, ms: number) => {
    clearTimeout(timer.current);
    setNote({ id, text });
    timer.current = window.setTimeout(() => setNote(null), ms);
  };
  const [peeking, setPeeking] = useState(false);
  useAppEvent("board-peek", setPeeking);
  useAppEvent("in-clipboard", (id) => show(id, "В буфере, жми Ctrl+V", NOTE_MS.arrived));

  const copy = (id: string) =>
    commands.copyItem(id).then(
      () => show(id, "Скопировано", NOTE_MS.copied),
      () => show(id, "Не скопировалось", NOTE_MS.arrived),
    );

  return { items, note, peeking, copy };
}
