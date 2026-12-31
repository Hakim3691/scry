#!/usr/bin/env python3
"""Verify exported ONNX artifact matches SHA256SUMS.txt and expected shapes."""

import argparse
import hashlib
import json
from pathlib import Path
import numpy as np
import onnxruntime as ort


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--dist-dir", default="dist/onnx")
    args = parser.parse_args()

    dist_dir = Path(args.dist_dir)
    manifest = json.loads((dist_dir / "model_manifest.json").read_text(encoding="utf-8"))
    onnx_file = dist_dir / manifest["artifact"]
    sums_lines = (dist_dir / "SHA256SUMS.txt").read_text(encoding="utf-8").strip().splitlines()

    actual_sha = hashlib.sha256(onnx_file.read_bytes()).hexdigest()
    expected_entry = f"{actual_sha}  {onnx_file.name}"
    assert expected_entry in sums_lines, f"SHA256 mismatch: {actual_sha} vs {sums_lines}"

    sess = ort.InferenceSession(str(onnx_file), providers=["CPUExecutionProvider"])
    c_len = int(manifest["context_len"])
    h_len = int(manifest["horizon_len"])

    for b in (1, 3):
        out = sess.run(
            None,
            {
                "context": np.zeros((b, c_len), dtype=np.float32),
                "group_ids": np.arange(b, dtype=np.int64),
                "future_covariates": np.zeros((b, h_len), dtype=np.float32),
            },
        )[0]
        assert out.shape[0] == b, f"Expected batch {b}, got {out.shape}"

    print(f"VERIFIED: {onnx_file.name} sha256={actual_sha[:16]}... shapes={manifest['validation']['shapes']}")


if __name__ == "__main__":
    main()
