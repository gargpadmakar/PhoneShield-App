#!/usr/bin/env python3
"""
Quick verification utility for mobile_face_net.tflite.

Usage:
    python verify_tflite.py \
        --model mobile_face_net.tflite \
        --same-a dataset/owner/1.jpg \
        --same-b dataset/owner/2.jpg \
        --diff   dataset/stranger/1.jpg
"""

from __future__ import annotations

import argparse
from pathlib import Path

import cv2
import numpy as np
import tensorflow as tf

from train_and_export_tflite import FaceCropper


def extract_embedding(
    interpreter: tf.lite.Interpreter,
    cropper: FaceCropper,
    image_path: Path,
) -> np.ndarray:
    bgr = cv2.imread(str(image_path))
    if bgr is None:
        raise FileNotFoundError(f"Could not read image: {image_path}")
    face_112 = cropper.crop_face_112(bgr)
    if face_112 is None:
        raise ValueError(f"Could not extract a valid 112x112 face crop from: {image_path}")

    input_details = interpreter.get_input_details()[0]
    output_details = interpreter.get_output_details()[0]

    batch = np.expand_dims(face_112.astype(np.float32), axis=0)
    interpreter.set_tensor(input_details["index"], batch)
    interpreter.invoke()
    emb = interpreter.get_tensor(output_details["index"])[0]
    norm = np.linalg.norm(emb)
    return emb / max(norm, 1e-6)


def cosine_similarity(a: np.ndarray, b: np.ndarray) -> float:
    return float(np.dot(a, b) / max(np.linalg.norm(a) * np.linalg.norm(b), 1e-6))


def main() -> None:
    parser = argparse.ArgumentParser(description="Verify mobile_face_net.tflite cosine similarities.")
    parser.add_argument(
        "--model",
        type=Path,
        default=Path(__file__).resolve().parent / "mobile_face_net.tflite",
    )
    parser.add_argument("--same-a", type=Path, required=True, help="First image of Person A")
    parser.add_argument("--same-b", type=Path, required=True, help="Second image of Person A")
    parser.add_argument("--diff", type=Path, required=True, help="Image of Person B (stranger)")
    args = parser.parse_args()

    if not args.model.exists():
        raise FileNotFoundError(f"TFLite model not found: {args.model}")

    interpreter = tf.lite.Interpreter(model_path=str(args.model))
    interpreter.allocate_tensors()

    in_det = interpreter.get_input_details()[0]
    out_det = interpreter.get_output_details()[0]
    print(f"Loaded model: {args.model}")
    print(f"Input shape : {in_det['shape'].tolist()} ({in_det['dtype']})")
    print(f"Output shape: {out_det['shape'].tolist()} ({out_det['dtype']})")

    cropper = FaceCropper()
    emb_a1 = extract_embedding(interpreter, cropper, args.same_a)
    emb_a2 = extract_embedding(interpreter, cropper, args.same_b)
    emb_b = extract_embedding(interpreter, cropper, args.diff)

    same_cos = cosine_similarity(emb_a1, emb_a2)
    diff_cos = cosine_similarity(emb_a1, emb_b)

    print(f"Same-person cosine similarity      : {same_cos:.4f}")
    print(f"Different-person cosine similarity : {diff_cos:.4f}")
    print(f"Separation margin                  : {same_cos - diff_cos:.4f}")


if __name__ == "__main__":
    main()
