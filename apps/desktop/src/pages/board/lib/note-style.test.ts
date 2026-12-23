import { expect, test } from "bun:test";

import { noteStyle } from "./note-style";

const look = (text: string) => noteStyle(text).look;

test("ссылка узнаётся, только когда она одна", () => {
  expect(noteStyle("https://www.habr.com/ru/articles/1?x=%D0%B0")).toEqual({
    look: "link",
    host: "habr.com",
    rest: "/ru/articles/1?x=а",
  });
  expect(look("глянь потом на досуге https://habr.com")).toBe("plain");
  expect(look("https://a.b/%E0%A4%A")).toBe("link");
});

test("короткое крупно, списки с заголовком, код моноширинно", () => {
  expect(look("4821")).toBe("short");
  expect(look("Купить\nмолоко\nхлеб")).toBe("titled");
  expect(look("const a = 1;\nconst b = 2;")).toBe("code");
  expect(look("Сегодня был длинный день, и я многое успел сделать; завтра продолжу.")).toBe(
    "plain",
  );
});
