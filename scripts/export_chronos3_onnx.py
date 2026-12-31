#!/usr/bin/env python3
"""Export and INT8-quantize covariate amazon/chronos-3-mini to ONNX."""

import argparse
import hashlib
import json
from pathlib import Path
from types import SimpleNamespace
import numpy as np
import onnxruntime as ort
from onnxruntime.quantization import QuantType, quantize_dynamic
import torch


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def install_onnx_op_patches() -> None:
    """Replace torch ops that the legacy ONNX exporter cannot trace."""

    def nanmean(x, dim=None, keepdim=False, **kwargs):
        mask = ~torch.isnan(x)
        total = torch.where(mask, x, torch.zeros_like(x)).sum(dim=dim, keepdim=keepdim)
        count = mask.sum(dim=dim, keepdim=keepdim).clamp(min=1)
        return total / count

    def cummax(x, dim, **kwargs):
        dim = dim % x.ndim
        index = [slice(None)] * x.ndim
        index[dim] = 0
        running = x[tuple(index)]
        values = [running]
        for i in range(1, x.shape[dim]):
            index[dim] = i
            running = torch.maximum(running, x[tuple(index)])
            values.append(running)
        return SimpleNamespace(values=torch.stack(values, dim=dim), indices=None)

    def asinh(x):
        ax = torch.abs(x)
        return torch.sign(x) * torch.log(ax + torch.sqrt(ax * ax + 1))

    def sinh(x):
        return 0.5 * (torch.exp(x) - torch.exp(-x))

    def flip(x, dims):
        if isinstance(dims, int):
            dims = [dims]
        for d in dims:
            d = d % x.ndim
            idx = torch.arange(x.shape[d] - 1, -1, -1, device=x.device, dtype=torch.long)
            x = torch.index_select(x, d, idx)
        return x

    torch.nanmean = nanmean
    torch.Tensor.nanmean = lambda self, dim=None, keepdim=False, **kwargs: nanmean(self, dim, keepdim)
    torch.cummax = lambda x, dim, **kwargs: cummax(x, dim)
    torch.Tensor.cummax = lambda self, dim, **kwargs: cummax(self, dim)
    torch.asinh = torch.arcsinh = asinh
    torch.Tensor.asinh = torch.Tensor.arcsinh = lambda self, **kwargs: asinh(self)
    torch.sinh = sinh
    torch.Tensor.sinh = lambda self, **kwargs: sinh(self)
    torch.flip = flip
    torch.Tensor.flip = lambda self, dims, **kwargs: flip(self, dims)


class CovariateChronosAdapter(torch.nn.Module):
    """Wraps Chronos-3 covariate/quantile inference for ONNX export."""

    def __init__(self, pipeline, context_len: int, horizon_len: int):
        super().__init__()
        self.pipeline = pipeline
        self.context_len = context_len
        self.horizon_len = horizon_len
        # Inner model fallback when available; keeps graph exportable.
        self.inner = getattr(pipeline, "model", None)

    def forward(
        self,
        context: torch.Tensor,           # [B, C]
        group_ids: torch.Tensor,         # [B]
        future_covariates: torch.Tensor, # [B, H]
    ) -> torch.Tensor:
        if self.inner is not None and hasattr(self.inner, "forward"):
            patch_size = getattr(getattr(self.inner, "config", None), "output_patch_size", 16)
            num_output_patches = max(1, (self.horizon_len + patch_size - 1) // patch_size)
            out = self.inner(
                context=context,
                group_ids=group_ids,
                future_covariates=future_covariates,
                num_output_patches=num_output_patches,
            )
            if isinstance(out, dict):
                for key in ("quantile_preds", "predictions", "logits"):
                    if key in out:
                        return out[key]
            if isinstance(out, (tuple, list)):
                return out[0]
            return out
        raise RuntimeError("Chronos-3 inner module does not expose a traceable forward().")


def validate_onnx(onnx_path: Path, context_len: int, horizon_len: int) -> dict:
    sess = ort.InferenceSession(str(onnx_path), providers=["CPUExecutionProvider"])
    input_names = [i.name for i in sess.get_inputs()]
    output_names = [o.name for o in sess.get_outputs()]
    shapes_checked = {}

    for batch_size in (1, 3):
        feeds = {
            input_names[0]: np.random.randn(batch_size, context_len).astype(np.float32),
        }
        if len(input_names) >= 2:
            feeds[input_names[1]] = np.arange(batch_size, dtype=np.int64)
        if len(input_names) >= 3:
            cov = np.random.randn(batch_size, horizon_len).astype(np.float32)
            cov[:, -1] = np.nan
            feeds[input_names[2]] = cov

        preds = sess.run(None, feeds)[0]
        if not np.isfinite(preds[~np.isnan(preds)]).all():
            raise RuntimeError(f"Non-finite ONNX output for batch={batch_size}")
        shapes_checked[f"batch_{batch_size}"] = list(preds.shape)

    return {
        "inputs": input_names,
        "outputs": output_names,
        "shapes": shapes_checked,
    }


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--model-id", default="amazon/chronos-3-mini")
    parser.add_argument("--context-len", type=int, default=512)
    parser.add_argument("--horizon-len", type=int, default=64)
    parser.add_argument("--out-dir", default="dist/onnx")
    args = parser.parse_args()

    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    from chronos import Chronos3Pipeline  # chronos-forecasting>=3.0

    pipeline = Chronos3Pipeline.from_pretrained(
        args.model_id,
        dtype=torch.float32,
        device_map="cpu",
    )
    install_onnx_op_patches()

    wrapper = CovariateChronosAdapter(pipeline, args.context_len, args.horizon_len).eval()

    fp32_path = out_dir / "chronos3-mini-cov-fp32.onnx"
    int8_path = out_dir / f"chronos3-mini-c{args.context_len}-h{args.horizon_len}-cov-int8.onnx"

    dummy_context = torch.randn(1, args.context_len, dtype=torch.float32)
    dummy_groups = torch.zeros(1, dtype=torch.int64)
    dummy_cov = torch.randn(1, args.horizon_len, dtype=torch.float32)

    torch.onnx.export(
        wrapper,
        (dummy_context, dummy_groups, dummy_cov),
        str(fp32_path),
        input_names=["context", "group_ids", "future_covariates"],
        output_names=["quantile_preds"],
        dynamic_axes={
            "context": {0: "batch"},
            "group_ids": {0: "batch"},
            "future_covariates": {0: "batch"},
            "quantile_preds": {0: "batch"},
        },
        opset_version=17,
        do_constant_folding=True,
        dynamo=False,
    )

    quantize_dynamic(
        model_input=str(fp32_path),
        model_output=str(int8_path),
        weight_type=QuantType.QInt8,
    )

    report = validate_onnx(int8_path, args.context_len, args.horizon_len)
    digest = sha256_file(int8_path)

    sums_path = out_dir / "SHA256SUMS.txt"
    sums_path.write_text(f"{digest}  {int8_path.name}\n", encoding="utf-8")

    manifest = {
        "model_id": args.model_id,
        "artifact": int8_path.name,
        "sha256": digest,
        "context_len": args.context_len,
        "horizon_len": args.horizon_len,
        "validation": report,
    }
    (out_dir / "model_manifest.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    fp32_path.unlink(missing_ok=True)
    print(json.dumps(manifest, indent=2))


if __name__ == "__main__":
    main()
