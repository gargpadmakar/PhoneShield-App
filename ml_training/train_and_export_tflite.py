#!/usr/bin/env python3
"""
Local Face Embedding Trainer & TFLite Exporter for PhoneShield.

Dataset structure:
    ml_training/dataset/
        owner/
            img1.jpg
            img2.jpg
            ...
        person_b/
            img1.jpg
            ...

Produces:
    - ml_training/mobile_face_net.tflite
    - app/src/main/assets/mobile_face_net.tflite (copied automatically)

Exact TFLite signature expected by TfliteFaceEmbedder.kt:
    - Input : [1, 112, 112, 3] FLOAT32 RGB normalized to [-1.0, 1.0]
    - Output: [1, 128]         FLOAT32 L2-normalized embedding vector
"""

from __future__ import annotations

import argparse
import os
import shutil
from pathlib import Path
from typing import List, Optional, Tuple

import cv2
import numpy as np
import tensorflow as tf
from sklearn.model_selection import train_test_split

try:
    import mediapipe as mp
    HAS_MEDIAPIPE = True
except Exception:
    HAS_MEDIAPIPE = False


INPUT_SIZE = 112
EMBEDDING_DIM = 128
AUTOTUNE = tf.data.AUTOTUNE


class FaceCropper:
    """Detects and aligns/crops the primary face to 112x112 RGB [-1, 1]."""

    def __init__(self) -> None:
        self._mp_detector = None
        if HAS_MEDIAPIPE:
            self._mp_detector = mp.solutions.face_detection.FaceDetection(
                model_selection=0,
                min_detection_confidence=0.5,
            )
        cascade_path = os.path.join(
            cv2.data.haarcascades,
            "haarcascade_frontalface_default.xml",
        )
        self._haar = cv2.CascadeClassifier(cascade_path)

    def crop_face_112(self, bgr_image: np.ndarray) -> Optional[np.ndarray]:
        if bgr_image is None or bgr_image.size == 0:
            return None

        h, w = bgr_image.shape[:2]
        rgb = cv2.cvtColor(bgr_image, cv2.COLOR_BGR2RGB)
        box = self._detect_mediapipe(rgb, w, h) or self._detect_haar(bgr_image, w, h)

        if box is None:
            # Fallback to centered square crop when dataset images are already tight face crops.
            side = min(h, w)
            x0 = (w - side) // 2
            y0 = (h - side) // 2
            crop = rgb[y0 : y0 + side, x0 : x0 + side]
        else:
            x0, y0, x1, y1 = box
            crop = rgb[y0:y1, x0:x1]

        if crop.size == 0:
            return None

        resized = cv2.resize(crop, (INPUT_SIZE, INPUT_SIZE), interpolation=cv2.INTER_AREA)
        normalized = (resized.astype(np.float32) - 127.5) / 128.0
        return normalized

    def _detect_mediapipe(
        self,
        rgb: np.ndarray,
        w: int,
        h: int,
    ) -> Optional[Tuple[int, int, int, int]]:
        if self._mp_detector is None:
            return None
        results = self._mp_detector.process(rgb)
        if not results.detections:
            return None

        best = max(results.detections, key=lambda d: d.score[0] if d.score else 0.0)
        rel = best.location_data.relative_bounding_box
        bw = int(rel.width * w)
        bh = int(rel.height * h)
        bx = int(rel.xmin * w)
        by = int(rel.ymin * h)
        return self._expand_and_clamp(bx, by, bx + bw, by + bh, w, h)

    def _detect_haar(
        self,
        bgr: np.ndarray,
        w: int,
        h: int,
    ) -> Optional[Tuple[int, int, int, int]]:
        gray = cv2.cvtColor(bgr, cv2.COLOR_BGR2GRAY)
        faces = self._haar.detectMultiScale(
            gray,
            scaleFactor=1.1,
            minNeighbors=4,
            minSize=(40, 40),
        )
        if len(faces) == 0:
            return None
        x, y, fw, fh = max(faces, key=lambda rect: rect[2] * rect[3])
        return self._expand_and_clamp(x, y, x + fw, y + fh, w, h)

    @staticmethod
    def _expand_and_clamp(
        x0: int,
        y0: int,
        x1: int,
        y1: int,
        w: int,
        h: int,
    ) -> Optional[Tuple[int, int, int, int]]:
        bw = max(1, x1 - x0)
        bh = max(1, y1 - y0)
        pad_x = int(bw * 0.12)
        pad_top = int(bh * 0.15)
        pad_bottom = int(bh * 0.10)
        cx0 = max(0, x0 - pad_x)
        cy0 = max(0, y0 - pad_top)
        cx1 = min(w, x1 + pad_x)
        cy1 = min(h, y1 + pad_bottom)
        if cx1 - cx0 < 16 or cy1 - cy0 < 16:
            return None
        return cx0, cy0, cx1, cy1


def load_dataset(
    dataset_dir: Path,
    cropper: FaceCropper,
) -> Tuple[np.ndarray, np.ndarray, List[str]]:
    if not dataset_dir.exists():
        raise FileNotFoundError(
            f"Dataset folder not found: {dataset_dir}. "
            "Create dataset/<person_name>/*.jpg folders with >= 2 people."
        )

    valid_exts = {".jpg", ".jpeg", ".png", ".webp", ".bmp"}
    class_dirs = sorted([d for d in dataset_dir.iterdir() if d.is_dir()])
    if len(class_dirs) < 2:
        raise ValueError(
            f"Expected at least 2 person subdirectories in {dataset_dir}, found {len(class_dirs)}."
        )

    images: List[np.ndarray] = []
    labels: List[int] = []
    class_names: List[str] = []

    for label_idx, person_dir in enumerate(class_dirs):
        person_imgs = sorted(
            p for p in person_dir.iterdir() if p.is_file() and p.suffix.lower() in valid_exts
        )
        kept = 0
        for img_path in person_imgs:
            bgr = cv2.imread(str(img_path))
            cropped = cropper.crop_face_112(bgr)
            if cropped is None:
                continue
            images.append(cropped)
            labels.append(label_idx)
            kept += 1
        if kept > 0:
            class_names.append(person_dir.name)

    if len(images) < 4 or len(set(labels)) < 2:
        raise ValueError(
            f"Insufficient usable face samples loaded ({len(images)} images across {len(set(labels))} identities)."
        )

    return np.stack(images, axis=0), np.array(labels, dtype=np.int32), class_names


class ArcMarginCosineFaceLayer(tf.keras.layers.Layer):
    """
    CosineFace (Large Margin Cosine Loss) head over L2-normalized 128D embeddings.
    Encourages compact intra-person angles and wide inter-person separation while
    keeping the backbone embedding head generalizable to unseen identities.
    """

    def __init__(self, num_classes: int, scale: float = 24.0, margin: float = 0.30, **kwargs):
        super().__init__(**kwargs)
        self.num_classes = num_classes
        self.scale = scale
        self.margin = margin

    def build(self, input_shape):
        emb_dim = int(input_shape[0][-1])
        self.w = self.add_weight(
            name="class_centers",
            shape=(emb_dim, self.num_classes),
            initializer="glorot_uniform",
            trainable=True,
        )

    def call(self, inputs, training=False):
        embeddings, labels = inputs
        w_norm = tf.math.l2_normalize(self.w, axis=0)
        cosine = tf.matmul(embeddings, w_norm)
        if not training:
            return cosine * self.scale

        one_hot = tf.one_hot(tf.cast(labels, tf.int32), depth=self.num_classes)
        target_logits = cosine - self.margin
        logits = cosine * (1.0 - one_hot) + target_logits * one_hot
        return logits * self.scale


def build_embedding_model(embedding_dim: int = EMBEDDING_DIM) -> tf.keras.Model:
    """
    Lightweight MobileNetV2 backbone (frozen initially for transfer learning)
    followed by GlobalDepthwise-style pooling + Dense + BatchNorm + L2-normalize head.
    Input : [None, 112, 112, 3] float32 in [-1, 1]
    Output: [None, 128]         float32 L2-normalized unit vector
    """
    inputs = tf.keras.Input(shape=(INPUT_SIZE, INPUT_SIZE, 3), dtype=tf.float32, name="face_input")

    # MobileNetV2 supports 96/128/160/224 directly; resize internally only if weights require,
    # or build with input_shape=(112, 112, 3) using include_top=False (supported in TF 2.15+).
    backbone = tf.keras.applications.MobileNetV2(
        input_shape=(INPUT_SIZE, INPUT_SIZE, 3),
        alpha=0.75,
        include_top=False,
        weights="imagenet",
    )
    backbone.trainable = False

    x = backbone(inputs, training=False)
    x = tf.keras.layers.Conv2D(256, kernel_size=1, use_bias=False, name="proj_conv")(x)
    x = tf.keras.layers.BatchNormalization(name="proj_bn")(x)
    x = tf.keras.layers.ReLU(name="proj_relu")(x)

    # Spatial GlobalAverage + GlobalMax keeps geometric eye/nose/mouth structure better than Avg alone
    avg_pool = tf.keras.layers.GlobalAveragePooling2D()(x)
    max_pool = tf.keras.layers.GlobalMaxPooling2D()(x)
    x = tf.keras.layers.Concatenate()([avg_pool, max_pool])
    x = tf.keras.layers.Dropout(0.30)(x)

    x = tf.keras.layers.Dense(
        embedding_dim,
        use_bias=False,
        kernel_regularizer=tf.keras.regularizers.l2(1e-4),
        name="embedding_dense",
    )(x)
    x = tf.keras.layers.BatchNormalization(name="embedding_bn")(x)
    outputs = tf.keras.layers.Lambda(
        lambda t: tf.math.l2_normalize(t, axis=-1),
        name="l2_embedding",
    )(x)

    return tf.keras.Model(inputs=inputs, outputs=outputs, name="PhoneShieldMobileFaceNet")


def batch_hard_triplet_loss(labels: tf.Tensor, embeddings: tf.Tensor, margin: float = 0.35) -> tf.Tensor:
    """Cosine-distance Batch-Hard / Semi-Hard Triplet Loss on unit L2 embeddings."""
    sim = tf.matmul(embeddings, embeddings, transpose_b=True)
    dist = tf.maximum(0.0, 1.0 - sim)

    labels_eq = tf.equal(tf.expand_dims(labels, 0), tf.expand_dims(labels, 1))
    not_self = tf.logical_not(tf.eye(tf.shape(labels)[0], dtype=tf.bool))
    pos_mask = tf.cast(tf.logical_and(labels_eq, not_self), tf.float32)
    neg_mask = tf.cast(tf.logical_not(labels_eq), tf.float32)

    hardest_pos = tf.reduce_max(dist * pos_mask, axis=1)
    # Ignore invalid negatives by adding large constant where mask == 0
    max_dist = tf.reduce_max(dist)
    hardest_neg = tf.reduce_min(dist + max_dist * (1.0 - neg_mask), axis=1)

    has_pos = tf.cast(tf.reduce_sum(pos_mask, axis=1) > 0.0, tf.float32)
    has_neg = tf.cast(tf.reduce_sum(neg_mask, axis=1) > 0.0, tf.float32)
    valid = has_pos * has_neg

    losses = tf.maximum(0.0, hardest_pos - hardest_neg + margin) * valid
    return tf.reduce_sum(losses) / tf.maximum(1.0, tf.reduce_sum(valid))


def augment_face(image: tf.Tensor) -> tf.Tensor:
    image = tf.image.random_flip_left_right(image)
    image = tf.image.random_brightness(image, max_delta=0.18)
    image = tf.image.random_contrast(image, lower=0.80, upper=1.20)
    return tf.clip_by_value(image, -1.0, 1.0)


def build_tf_dataset(
    images: np.ndarray,
    labels: np.ndarray,
    batch_size: int,
    training: bool,
) -> tf.data.Dataset:
    ds = tf.data.Dataset.from_tensor_slices((images, labels))
    if training:
        ds = ds.shuffle(buffer_size=max(len(images), 64), reshuffle_each_iteration=True)
        ds = ds.map(lambda img, lbl: (augment_face(img), lbl), num_parallel_calls=AUTOTUNE)
    return ds.batch(batch_size).prefetch(AUTOTUNE)


def train(
    dataset_dir: Path,
    output_tflite: Path,
    android_asset_path: Path,
    epochs: int,
    batch_size: int,
    learning_rate: float,
) -> None:
    cropper = FaceCropper()
    images, labels, class_names = load_dataset(dataset_dir, cropper)
    num_classes = len(class_names)
    print(f"Loaded {len(images)} face crops across {num_classes} identities: {class_names}")

    can_stratify = len(images) >= num_classes * 3 and all(np.sum(labels == c) >= 2 for c in range(num_classes))
    if can_stratify:
        x_train, x_val, y_train, y_val = train_test_split(
            images,
            labels,
            test_size=0.2,
            random_state=42,
            stratify=labels,
        )
    else:
        x_train, y_train = images, labels
        x_val, y_val = images, labels

    train_ds = build_tf_dataset(x_train, y_train, batch_size=batch_size, training=True)
    val_ds = build_tf_dataset(x_val, y_val, batch_size=batch_size, training=False)

    embedding_model = build_embedding_model(EMBEDDING_DIM)
    cosface_head = ArcMarginCosineFaceLayer(num_classes=num_classes, scale=24.0, margin=0.30)
    ce_loss_fn = tf.keras.losses.SparseCategoricalCrossentropy(from_logits=True)
    optimizer = tf.keras.optimizers.Adam(learning_rate=learning_rate)

    trainable_vars = embedding_model.trainable_variables + cosface_head.trainable_variables

    @tf.function
    def train_step(batch_imgs, batch_lbls):
        with tf.GradientTape() as tape:
            embs = embedding_model(batch_imgs, training=True)
            logits = cosface_head((embs, batch_lbls), training=True)
            loss_cos = ce_loss_fn(batch_lbls, logits)
            loss_tri = batch_hard_triplet_loss(batch_lbls, embs, margin=0.35)
            loss_reg = tf.add_n(embedding_model.losses) if embedding_model.losses else 0.0
            total_loss = loss_cos + 0.5 * loss_tri + loss_reg
        grads = tape.gradient(total_loss, trainable_vars)
        optimizer.apply_gradients(zip(grads, trainable_vars))
        return total_loss, loss_cos, loss_tri

    for epoch in range(1, epochs + 1):
        epoch_losses = []
        for batch_imgs, batch_lbls in train_ds:
            total_l, cos_l, tri_l = train_step(batch_imgs, batch_lbls)
            epoch_losses.append(float(total_l))

        # Evaluate intra-class vs inter-class cosine similarity on validation split
        val_embs = []
        val_lbls = []
        for v_imgs, v_lbls in val_ds:
            val_embs.append(embedding_model(v_imgs, training=False).numpy())
            val_lbls.append(v_lbls.numpy())
        val_embs_np = np.concatenate(val_embs, axis=0)
        val_lbls_np = np.concatenate(val_lbls, axis=0)
        sim_matrix = val_embs_np @ val_embs_np.T
        same_mask = (val_lbls_np[:, None] == val_lbls_np[None, :]) & (~np.eye(len(val_lbls_np), dtype=bool))
        diff_mask = val_lbls_np[:, None] != val_lbls_np[None, :]
        same_mean = float(np.mean(sim_matrix[same_mask])) if np.any(same_mask) else 1.0
        diff_mean = float(np.mean(sim_matrix[diff_mask])) if np.any(diff_mask) else 0.0

        print(
            f"Epoch {epoch:02d}/{epochs:02d} | loss={np.mean(epoch_losses):.4f} "
            f"| val_same_cos={same_mean:.3f} | val_diff_cos={diff_mean:.3f}"
        )

    export_tflite(embedding_model, output_tflite, android_asset_path)


def export_tflite(
    embedding_model: tf.keras.Model,
    output_tflite: Path,
    android_asset_path: Path,
) -> None:
    concrete = tf.function(
        lambda x: embedding_model(x, training=False)
    ).get_concrete_function(
        tf.TensorSpec(shape=[1, INPUT_SIZE, INPUT_SIZE, 3], dtype=tf.float32, name="face_input")
    )

    converter = tf.lite.TFLiteConverter.from_concrete_functions([concrete], embedding_model)
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    tflite_bytes = converter.convert()

    output_tflite.parent.mkdir(parents=True, exist_ok=True)
    output_tflite.write_bytes(tflite_bytes)
    print(f"Exported TFLite model ({len(tflite_bytes) / 1024:.1f} KB) -> {output_tflite}")

    android_asset_path.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(output_tflite, android_asset_path)
    print(f"Copied TFLite model to Android assets -> {android_asset_path}")

    # Sanity-check exact tensor contract
    interpreter = tf.lite.Interpreter(model_path=str(output_tflite))
    interpreter.allocate_tensors()
    in_det = interpreter.get_input_details()[0]
    out_det = interpreter.get_output_details()[0]
    print(f"Verified TFLite input : shape={in_det['shape'].tolist()}, dtype={in_det['dtype']}")
    print(f"Verified TFLite output: shape={out_det['shape'].tolist()}, dtype={out_det['dtype']}")


def main() -> None:
    root = Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser(description="Train & export PhoneShield MobileFaceNet TFLite model.")
    parser.add_argument(
        "--dataset",
        type=Path,
        default=Path(__file__).resolve().parent / "dataset",
        help="Path to dataset/<person_name>/*.jpg",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=Path(__file__).resolve().parent / "mobile_face_net.tflite",
        help="Output .tflite path",
    )
    parser.add_argument(
        "--android-asset",
        type=Path,
        default=root / "app" / "src" / "main" / "assets" / "mobile_face_net.tflite",
        help="Target Android assets path",
    )
    parser.add_argument("--epochs", type=int, default=20)
    parser.add_argument("--batch-size", type=int, default=16)
    parser.add_argument("--lr", type=float, default=1e-3)
    args = parser.parse_args()

    train(
        dataset_dir=args.dataset,
        output_tflite=args.output,
        android_asset_path=args.android_asset,
        epochs=args.epochs,
        batch_size=args.batch_size,
        learning_rate=args.lr,
    )


if __name__ == "__main__":
    main()
