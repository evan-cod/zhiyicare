from __future__ import annotations

import json
import sys
from pathlib import Path


def main() -> int:
    work = Path(sys.argv[1]).parent
    try:
        manifest = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
        output = work / manifest["output"]
        from rapidocr import RapidOCR

        engine = RapidOCR()
        pages = []
        for image in manifest["images"]:
            result = engine(str(work / image["path"]))
            txts = result.txts or ()
            scores = result.scores or ()
            boxes = result.boxes.tolist() if result.boxes is not None else []
            lines = []
            for index, text in enumerate(txts):
                lines.append({
                    "text": text,
                    "score": scores[index] if index < len(scores) else None,
                    "box": boxes[index] if index < len(boxes) else None,
                })
            pages.append({"sourceRef": image["sourceRef"], "lines": lines})
        output.write_text(json.dumps({"pages": pages}, ensure_ascii=False), encoding="utf-8")
        return 0
    except Exception:
        try:
            output = work / manifest["output"]
            output.write_text(json.dumps({
                "error": {"code": "OCR_FAILED", "message": "图片内容无法识别，请上传更清晰的图片或文字版"}
            }), encoding="utf-8")
        except Exception:
            return 2
        return 0


if __name__ == "__main__":
    raise SystemExit(main())
