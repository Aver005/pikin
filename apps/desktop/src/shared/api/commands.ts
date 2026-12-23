import { invoke } from "@tauri-apps/api/core";

export type ItemKind = "image" | "video" | "note" | "file";

export interface BoardItem {
  id: string;
  name: string;
  kind: ItemKind;
  receivedAt: number;
  size: number;
  /** Начало заметки. */
  text?: string;
}

/** Физические пиксели от угла окна. */
export interface Rect {
  x: number;
  y: number;
  width: number;
  height: number;
}

export const commands = {
  boardItems: () => invoke<BoardItem[]>("board_items"),
  copyItem: (id: string) => invoke<void>("copy_item", { id }),
  openItem: (id: string) => invoke<void>("open_item", { id }),
  clearBoard: () => invoke<void>("clear_board"),
  openFolder: () => invoke<void>("open_folder"),
  invite: () => invoke<{ qr: string }>("invite"),
  placeBoard: (rect: Rect) => invoke<void>("place_board", { rect }),
  cancelPicker: () => invoke<void>("cancel_picker"),
};

export const thumbUrl = (id: string) => `http://thumb.localhost/${id}`;
