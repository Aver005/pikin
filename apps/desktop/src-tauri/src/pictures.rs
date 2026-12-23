//! Превью и буфер обмена средствами Windows: она сама умеет видео, HEIC и поворот снимка.

use std::{
    ffi::{OsStr, OsString},
    fs,
    io::{self, Cursor},
    mem::size_of,
    os::windows::ffi::{OsStrExt, OsStringExt},
    path::{Path, PathBuf},
    thread,
    time::Duration,
};

use image::{
    DynamicImage, ImageDecoder, ImageFormat, ImageReader, RgbImage,
    codecs::{bmp::BmpDecoder, jpeg::JpegEncoder},
};
use windows::{
    Win32::{
        Foundation::{GlobalFree, HANDLE, HGLOBAL, HWND, SIZE},
        Graphics::Gdi::{
            BI_RGB, BITMAP, BITMAPINFO, BITMAPINFOHEADER, DIB_RGB_COLORS, DeleteObject, GetDC,
            GetDIBits, GetObjectW, HBITMAP, ReleaseDC,
        },
        System::{
            Com::{COINIT_APARTMENTTHREADED, CoInitializeEx, CoUninitialize},
            DataExchange::{
                CloseClipboard, EmptyClipboard, GetClipboardData, OpenClipboard, SetClipboardData,
            },
            Memory::{GMEM_MOVEABLE, GlobalAlloc, GlobalLock, GlobalSize, GlobalUnlock},
            Ole::{CF_DIB, CF_HDROP, CF_UNICODETEXT, CLIPBOARD_FORMAT},
        },
        UI::Shell::{
            DROPFILES, DragQueryFileW, HDROP, IShellItemImageFactory, SHCreateItemFromParsingName,
            SIIGBF_BIGGERSIZEOK,
        },
    },
    core::HSTRING,
};

use crate::board::{Item, Kind};

const THUMB_SIZE: i32 = 480;
const THUMB_QUALITY: u8 = 86;
const CLIPBOARD_TRIES: u32 = 15;

pub fn thumbnail(path: &Path) -> io::Result<Vec<u8>> {
    let _com = Com::enter()?;
    let image = unsafe {
        let item: IShellItemImageFactory = SHCreateItemFromParsingName(&HSTRING::from(path), None)?;
        let bitmap = item.GetImage(
            SIZE {
                cx: THUMB_SIZE,
                cy: THUMB_SIZE,
            },
            SIIGBF_BIGGERSIZEOK,
        )?;
        let image = pixels(bitmap);
        let _ = DeleteObject(bitmap.into());
        image?
    };
    let mut jpeg = Vec::new();
    JpegEncoder::new_with_quality(&mut jpeg, THUMB_QUALITY)
        .encode_image(&image)
        .map_err(io::Error::other)?;
    Ok(jpeg)
}

unsafe fn pixels(bitmap: HBITMAP) -> io::Result<RgbImage> {
    let mut size = BITMAP::default();
    unsafe {
        GetObjectW(
            bitmap.into(),
            size_of::<BITMAP>() as i32,
            Some((&raw mut size).cast()),
        )
    };
    let (width, height) = (size.bmWidth, size.bmHeight.abs());
    let mut info = BITMAPINFO {
        // Отрицательная высота — строки сверху вниз.
        bmiHeader: header(width, -height, 32),
        ..Default::default()
    };
    let mut bgra = vec![0u8; (width * height * 4) as usize];
    let lines = unsafe {
        let screen = GetDC(None);
        let into = Some(bgra.as_mut_ptr().cast());
        let lines = GetDIBits(
            screen,
            bitmap,
            0,
            height as u32,
            into,
            &mut info,
            DIB_RGB_COLORS,
        );
        ReleaseDC(None, screen);
        lines
    };
    if lines == 0 {
        return Err(io::Error::other("Windows не отдала превью"));
    }
    let rgb = bgra
        .as_chunks::<4>()
        .0
        .iter()
        .flat_map(|p| [p[2], p[1], p[0]])
        .collect();
    RgbImage::from_raw(width as u32, height as u32, rgb)
        .ok_or_else(|| io::Error::other("превью неполное"))
}

fn header(width: i32, height: i32, bits: u16) -> BITMAPINFOHEADER {
    BITMAPINFOHEADER {
        biSize: size_of::<BITMAPINFOHEADER>() as u32,
        biWidth: width,
        biHeight: height,
        biPlanes: 1,
        biBitCount: bits,
        biCompression: BI_RGB.0,
        ..Default::default()
    }
}

/// Кладёт сразу изображение и файл: чат возьмёт картинку, Проводник — файл.
///
/// Большое фото разбирается секунду. Если за это время попросили другое, `wanted` вернёт
/// `false`, и старое уже не затрёт новое. Ответ — легло ли фото в буфер.
pub fn copy(item: &Item, owner: isize, wanted: impl Fn() -> bool) -> io::Result<bool> {
    let image = (item.kind == Kind::Image)
        .then(|| dib(&item.path))
        .and_then(Result::ok);
    let note = if item.kind == Kind::Note {
        Some(wide_text(&fs::read(&item.path)?))
    } else {
        None
    };
    let files = file_list(&item.path);
    // Владелец обязателен: без него Windows не даёт положить данные после очистки.
    let _open = Clipboard::open(HWND(owner as _))?;
    if !wanted() {
        return Ok(false);
    }
    unsafe { EmptyClipboard()? };
    // У заметки только текст: увидев рядом файл, чат прикрепил бы его вместо вставки.
    if let Some(note) = note {
        put(CF_UNICODETEXT, &note)?;
        return Ok(true);
    }
    if let Some(image) = image {
        put(CF_DIB, &image)?;
    }
    put(CF_HDROP, &files)?;
    Ok(true)
}

pub enum Clip {
    Files(Vec<PathBuf>),
    Text(String),
    /// Снимок экрана и прочее без своего файла, уже в PNG.
    Picture(Vec<u8>),
}

/// Что сейчас в буфере. `None` — пусто или непонятное.
pub fn read_clipboard(owner: isize) -> io::Result<Option<Clip>> {
    let open = Clipboard::open(HWND(owner as _))?;
    if let Some(drop) = clip_data(CF_HDROP) {
        return Ok(Some(Clip::Files(unsafe { dropped_files(HDROP(drop.0)) })));
    }
    if let Some(text) = clip_data(CF_UNICODETEXT).map(clip_bytes) {
        let units = text
            .as_chunks::<2>()
            .0
            .iter()
            .map(|pair| u16::from_le_bytes([pair[0], pair[1]]));
        let text =
            String::from_utf16_lossy(&units.take_while(|&unit| unit != 0).collect::<Vec<_>>());
        return Ok((!text.trim().is_empty()).then_some(Clip::Text(text)));
    }
    let Some(dib) = clip_data(CF_DIB).map(clip_bytes) else {
        return Ok(None);
    };
    // Разбор большой картинки долгий, буфер на это время держать нельзя.
    drop(open);
    let picture =
        BmpDecoder::new_without_file_header(Cursor::new(dib)).map_err(io::Error::other)?;
    let picture = DynamicImage::from_decoder(picture).map_err(io::Error::other)?;
    let mut png = Cursor::new(Vec::new());
    picture
        .to_rgb8()
        .write_to(&mut png, ImageFormat::Png)
        .map_err(io::Error::other)?;
    Ok(Some(Clip::Picture(png.into_inner())))
}

fn clip_data(format: CLIPBOARD_FORMAT) -> Option<HANDLE> {
    unsafe { GetClipboardData(format.0.into()) }.ok()
}

fn clip_bytes(data: HANDLE) -> Vec<u8> {
    unsafe {
        let memory = HGLOBAL(data.0);
        let source = GlobalLock(memory).cast::<u8>();
        if source.is_null() {
            return Vec::new();
        }
        let bytes = std::slice::from_raw_parts(source, GlobalSize(memory)).to_vec();
        let _ = GlobalUnlock(memory);
        bytes
    }
}

unsafe fn dropped_files(drop: HDROP) -> Vec<PathBuf> {
    let count = unsafe { DragQueryFileW(drop, u32::MAX, None) };
    let path = |index| {
        let mut name = vec![0; unsafe { DragQueryFileW(drop, index, None) } as usize + 1];
        let size = unsafe { DragQueryFileW(drop, index, Some(&mut name)) } as usize;
        PathBuf::from(OsString::from_wide(&name[..size]))
    };
    (0..count).map(path).collect()
}

fn dib(path: &Path) -> io::Result<Vec<u8>> {
    let mut decoder = ImageReader::open(path)?
        .with_guessed_format()?
        .into_decoder()
        .map_err(io::Error::other)?;
    let orientation = decoder.orientation().map_err(io::Error::other)?;
    let mut image = DynamicImage::from_decoder(decoder).map_err(io::Error::other)?;
    image.apply_orientation(orientation);
    Ok(to_dib(&image.into_rgb8()))
}

// 24 бита без прозрачности: прозрачность в этом формате программы понимают по-разному.
fn to_dib(image: &RgbImage) -> Vec<u8> {
    let (width, height) = image.dimensions();
    let row = (width as usize * 3).next_multiple_of(4);
    let header = header(width as i32, height as i32, 24);
    let head = unsafe {
        std::slice::from_raw_parts(
            (&raw const header).cast::<u8>(),
            size_of::<BITMAPINFOHEADER>(),
        )
    };
    let mut out = Vec::with_capacity(head.len() + row * height as usize);
    out.extend_from_slice(head);
    for line in image.as_raw().chunks_exact(width as usize * 3).rev() {
        out.extend(
            line.as_chunks::<3>()
                .0
                .iter()
                .flat_map(|p| [p[2], p[1], p[0]]),
        );
        out.resize(out.len().next_multiple_of(4), 0);
    }
    out
}

// Windows ждёт UTF-16, строки через CRLF и ноль в конце.
pub fn wide_text(bytes: &[u8]) -> Vec<u8> {
    let text = String::from_utf8_lossy(bytes);
    let text = text
        .trim_start_matches('\u{feff}')
        .replace("\r\n", "\n")
        .replace('\n', "\r\n");
    text.encode_utf16()
        .chain([0])
        .flat_map(u16::to_le_bytes)
        .collect()
}

fn file_list(path: &Path) -> Vec<u8> {
    let head = DROPFILES {
        pFiles: size_of::<DROPFILES>() as u32,
        fWide: true.into(),
        ..Default::default()
    };
    let head = unsafe {
        std::slice::from_raw_parts((&raw const head).cast::<u8>(), size_of::<DROPFILES>())
    };
    // Список заканчивается двумя нулями: конец имени и конец списка.
    let name = OsStr::new(path)
        .encode_wide()
        .chain([0, 0])
        .flat_map(u16::to_le_bytes);
    head.iter().copied().chain(name).collect()
}

fn put(format: CLIPBOARD_FORMAT, bytes: &[u8]) -> io::Result<()> {
    let memory = global(bytes)?;
    // Приняв память, Windows освобождает её сама. Отказала — освобождаем мы.
    if let Err(error) = unsafe { SetClipboardData(format.0.into(), Some(HANDLE(memory.0))) } {
        let _ = unsafe { GlobalFree(Some(memory)) };
        return Err(error.into());
    }
    Ok(())
}

/// Копия данных в памяти, которую можно отдать другой программе.
pub fn global(bytes: &[u8]) -> io::Result<HGLOBAL> {
    unsafe {
        let memory = GlobalAlloc(GMEM_MOVEABLE, bytes.len())?;
        let target = GlobalLock(memory);
        if target.is_null() {
            let error = io::Error::last_os_error();
            let _ = GlobalFree(Some(memory));
            return Err(error);
        }
        std::ptr::copy_nonoverlapping(bytes.as_ptr(), target.cast(), bytes.len());
        let _ = GlobalUnlock(memory);
        Ok(memory)
    }
}

struct Clipboard;

impl Clipboard {
    // Буфер бывает занят другой программой доли секунды, поэтому пробуем несколько раз.
    fn open(owner: HWND) -> io::Result<Self> {
        for _ in 0..CLIPBOARD_TRIES {
            if unsafe { OpenClipboard(Some(owner)) }.is_ok() {
                return Ok(Self);
            }
            thread::sleep(Duration::from_millis(20));
        }
        Err(io::Error::last_os_error())
    }
}

impl Drop for Clipboard {
    fn drop(&mut self) {
        let _ = unsafe { CloseClipboard() };
    }
}

pub struct Com;

impl Com {
    pub fn enter() -> io::Result<Self> {
        unsafe { CoInitializeEx(None, COINIT_APARTMENTTHREADED).ok()? };
        Ok(Self)
    }
}

impl Drop for Com {
    fn drop(&mut self) {
        unsafe { CoUninitialize() };
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn dib_rows_are_padded_and_bottom_up() {
        let mut image = RgbImage::new(1, 2);
        image.put_pixel(0, 0, image::Rgb([1, 2, 3]));
        image.put_pixel(0, 1, image::Rgb([4, 5, 6]));
        assert_eq!(
            to_dib(&image)[size_of::<BITMAPINFOHEADER>()..],
            [6, 5, 4, 0, 3, 2, 1, 0]
        );
    }

    #[test]
    fn note_becomes_windows_text() {
        let wide = wide_text("\u{feff}а\nб".as_bytes());
        let units: Vec<u16> = wide
            .chunks(2)
            .map(|b| u16::from_le_bytes([b[0], b[1]]))
            .collect();
        assert_eq!(String::from_utf16(&units).unwrap(), "а\r\nб\0");
    }

    #[test]
    fn windows_draws_a_thumbnail() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("a.png");
        RgbImage::from_pixel(1200, 600, image::Rgb([200, 30, 30]))
            .save(&path)
            .unwrap();
        let thumb = image::load_from_memory(&thumbnail(&path).unwrap())
            .unwrap()
            .into_rgb8();
        assert!(thumb.width() >= 400 && thumb.width() > thumb.height());
        let middle = thumb.get_pixel(thumb.width() / 2, thumb.height() / 2);
        assert!(middle[0] > 180 && middle[1] < 60, "{middle:?}");
    }
}
