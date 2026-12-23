/** Те же виды и цвета, что в проводнике на телефоне: файл узнаётся с обеих сторон. */
export interface FileType {
  label: string;
  color: string;
}

const TYPES: [FileType, string[]][] = [
  [{ label: "PDF", color: "#f2594b" }, ["pdf"]],
  [{ label: "DOC", color: "#4b8df8" }, ["doc", "docx", "odt", "rtf", "pages"]],
  [{ label: "XLS", color: "#35b36b" }, ["xls", "xlsx", "csv", "ods"]],
  [{ label: "PPT", color: "#f28a3c" }, ["ppt", "pptx", "odp", "key"]],
  [{ label: "TXT", color: "#b9b4c2" }, ["txt", "md", "log"]],
  [{ label: "ZIP", color: "#d9b64a" }, ["zip", "rar", "7z", "tar", "gz"]],
  [{ label: "APK", color: "#7ed957" }, ["apk", "apks", "xapk"]],
  [{ label: "MP3", color: "#c58cf5" }, ["mp3", "wav", "flac", "ogg", "m4a", "opus", "aac"]],
  [
    { label: "</>", color: "#4fc6d9" },
    ["json", "xml", "html", "js", "ts", "py", "kt", "yml", "sh"],
  ],
];

export function fileType(name: string): FileType {
  const ext = name.includes(".") ? name.split(".").pop()!.toLowerCase() : "";
  const known = TYPES.find(([, exts]) => exts.includes(ext));
  return known?.[0] ?? { label: ext.slice(0, 4).toUpperCase() || "ФАЙЛ", color: "#8f8a99" };
}
