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

export type KeepDays = 1 | 7 | 30 | null;

export interface Settings {
  folder: string;
  /** Выбранная папка недоступна, пока сохраняем в `folder`. */
  missingFolder: string | null;
  keepDays: KeepDays;
  /** Сколько файлов уйдёт в корзину сразу, если выбрать срок. */
  due: Record<string, number>;
  /** Принятое, что осталось в прежних папках. */
  leftBehind: { count: number; bytes: number };
  autostart: boolean;
  phones: { id: string; name: string }[];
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
  settings: () => invoke<Settings>("settings_view"),
  chooseFolder: () => invoke<void>("choose_folder"),
  gatherFiles: () => invoke<void>("gather_files"),
  setKeepDays: (days: KeepDays) => invoke<void>("set_keep_days", { days }),
  setAutostart: (on: boolean) => invoke<void>("set_autostart", { on }),
  forgetPhone: (id: string) => invoke<void>("forget_phone", { id }),
  pairPhone: () => invoke<void>("pair_phone"),
};

export const thumbUrl = (id: string) => `http://thumb.localhost/${id}`;
