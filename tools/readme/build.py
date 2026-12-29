#!/usr/bin/env python3
"""Draws the pictures of the README from the app's own screens.

    pip install playwright opencv-python-headless
    README_FILM=/tmp/film SCREENS_LANGUAGE=fr ./gradlew :app:testDebugUnitTest --rerun
    README_FILM=/tmp/film SCREENS_LANGUAGE=en ./gradlew :app:testDebugUnitTest --rerun
    python3 tools/readme/build.py /tmp/film

The test draws every screen into app/build/screens and films the loop into the folder, once per language. This
script lays them out with pictures.html, in Chrome, and writes the results into docs/.
"""

import subprocess
import sys
from pathlib import Path

import cv2
import numpy as np
from playwright.sync_api import sync_playwright

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SCREENS = ROOT / "app/build/screens"
DOCS = ROOT / "docs"
SCALE = 1.7
FRAME_MS = 48
LAST_FRAME_MS = 1_200
#: Each language of the README, and what its pictures add to their name.
LANGUAGES = {"en": ".en", "fr": ".fr"}
TRANSLATE = "lang => document.querySelectorAll(`[data-${lang}]`).forEach(it => { it.innerHTML = it.dataset[lang]; })"


def pictures() -> tuple[dict[str, list[np.ndarray]], dict]:
    """Writes the still pictures. Returns the card of the film at each step, by language, without the phone's screen."""
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch(channel="chrome")
        page = browser.new_page(viewport={"width": 1100, "height": 900}, device_scale_factor=2)
        page.goto((HERE / "pictures.html").as_uri())

        def dress(language: str, dark: bool) -> None:
            page.evaluate(TRANSLATE, language)
            page.evaluate(
                """([screens, dark]) => {
                    document.body.classList.toggle('dark', dark);
                    document.querySelectorAll('[data-screen]').forEach(it => {
                        const name = it.dataset.screen + (dark && it.closest('.shot') ? '-dark' : '');
                        it.style.backgroundImage = `url(${screens}/${name}.png)`;
                        if (!it.dataset.from) return;
                        it.style.height = it.dataset.to - it.dataset.from + 'px';
                        it.style.backgroundPosition = `0 -${it.dataset.from}px`;
                    });
                }""",
                [(SCREENS / language).as_uri(), dark],
            )
            page.wait_for_load_state("networkidle")
            page.evaluate("document.fonts.ready")

        for language, suffix in LANGUAGES.items():
            for dark in (False, True):
                dress(language, dark)
                for name in ("install", "report", "follow", "route"):
                    page.locator(f"#{name}").screenshot(path=DOCS / f"{name}-{'dark' if dark else 'light'}{suffix}.png", omit_background=True)
            page.locator("#themes").screenshot(path=DOCS / f"themes{suffix}.png", omit_background=True)

        page.close()
        page = browser.new_page(viewport={"width": 1100, "height": 900}, device_scale_factor=SCALE)
        page.goto((HERE / "pictures.html").as_uri())
        page.evaluate("document.fonts.ready")
        cards = {language: [] for language in LANGUAGES}
        for language, step in ((language, step) for language in LANGUAGES for step in range(4)):
            page.evaluate(TRANSLATE, language)
            page.evaluate("on => document.querySelectorAll('#hero li').forEach((it, i) => it.classList.toggle('on', i === on))", step)
            shot = page.locator("#hero").screenshot(omit_background=True)
            cards[language].append(cv2.imdecode(np.frombuffer(shot, np.uint8), cv2.IMREAD_UNCHANGED))
        slot = page.evaluate("""() => {
            const a = document.querySelector('#hero').getBoundingClientRect(), b = document.querySelector('#slot').getBoundingClientRect();
            return {x: b.x - a.x, y: b.y - a.y, width: b.width, height: b.height};
        }""")
        browser.close()
    return cards, {key: round(value * SCALE) for key, value in slot.items()}


def main() -> None:
    film = Path(sys.argv[1])
    DOCS.mkdir(exist_ok=True)
    cards, slot = pictures()
    for language, suffix in LANGUAGES.items():
        encode(film / language, cards[language], slot, DOCS / f"sidetrip{suffix}.webp")
    for file in sorted(DOCS.iterdir()):
        print(f"{file.stat().st_size / 1000:8.0f} ko  {file.name}")


def encode(film: Path, cards: list[np.ndarray], slot: dict, target: Path) -> None:
    x, y, width, height = slot["x"], slot["y"], slot["width"], slot["height"]
    steps = [int(line) - 1 for line in (film / "steps.txt").read_text().split()]
    names = [film / f"{index:04d}.png" for index in range(len(steps))]

    # The phone's rounded corners, drawn once.
    mask = np.zeros((height * 4, width * 4), np.uint8)
    radius = round(37 * SCALE * 4)
    cv2.rectangle(mask, (radius, 0), (width * 4 - radius, height * 4), 255, -1)
    cv2.rectangle(mask, (0, radius), (width * 4, height * 4 - radius), 255, -1)
    for corner in ((radius, radius), (width * 4 - radius, radius), (radius, height * 4 - radius), (width * 4 - radius, height * 4 - radius)):
        cv2.circle(mask, corner, radius, 255, -1)
    mask = cv2.resize(mask, (width, height), interpolation=cv2.INTER_AREA)
    inside = cv2.merge([mask] * 4)
    outside = cv2.bitwise_not(inside)

    size = f"{cards[0].shape[1]}x{cards[0].shape[0]}"
    encoder = subprocess.Popen(
        ["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "bgra", "-s", size, "-framerate", f"1000/{FRAME_MS}", "-i", "-",
         "-c:v", "libwebp_anim", "-pix_fmt", "bgra", "-lossless", "1", "-quality", "60", "-compression_level", "4", "-loop", "0", str(target)],
        stdin=subprocess.PIPE,
    )
    change = 0
    for index, (name, step) in enumerate(zip(names, steps)):
        if index and step != steps[index - 1]:
            change = index
        card = cards[step]
        fade = (index - change + 1) / 5
        if step and fade < 1:
            card = cv2.addWeighted(card, fade, cards[step - 1], 1 - fade, 0)
        screen = cv2.cvtColor(cv2.imread(str(name)), cv2.COLOR_BGR2BGRA)
        screen = cv2.resize(screen, (width, height), interpolation=cv2.INTER_AREA)
        out = card.copy()
        part = out[y:y + height, x:x + width]
        out[y:y + height, x:x + width] = cv2.add(cv2.multiply(screen, inside, scale=1 / 255), cv2.multiply(part, outside, scale=1 / 255))
        for _ in range(1 if index < len(names) - 1 else LAST_FRAME_MS // FRAME_MS):
            encoder.stdin.write(out.tobytes())
    encoder.stdin.close()
    if encoder.wait():
        sys.exit("ffmpeg failed")


if __name__ == "__main__":
    main()
