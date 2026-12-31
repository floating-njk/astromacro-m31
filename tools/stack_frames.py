from pathlib import Path
import cv2
import numpy as np

def load_stack(folder: Path) -> np.ndarray:
    paths = sorted(folder.glob("*.jpg"))
    frames = [cv2.imread(str(p), cv2.IMREAD_COLOR).astype(np.float32) for p in paths]
    if not frames:
        raise FileNotFoundError(f"No JPEGs in {folder}")
    return np.stack(frames, axis=0)

def stack_session(light_dir: Path, dark_dir: Path | None, out_path: Path) -> None:
    lights = load_stack(light_dir)
    if dark_dir and any(dark_dir.glob("*.jpg")):
        master_dark = np.median(load_stack(dark_dir), axis=0)
        lights = np.clip(lights - master_dark, 0, 255)
    stacked = np.mean(lights, axis=0)
    cv2.imwrite(str(out_path), np.clip(stacked, 0, 255).astype(np.uint8))

if __name__ == "__main__":
    base = Path("session_sample")
    stack_session(base / "LIGHT", base / "DARK", Path("stacked_out.png"))
