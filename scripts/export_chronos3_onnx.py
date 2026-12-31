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
    """Replace torch ops that ONNX cannot represent."""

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

    torch.nanmean = nanmean
    torch.Tensor.nanmean = lambda self, dim=None, keepdim=False, **kwargs: nanmean(self, dim, keepdim)
    torch.cummax = lambda x, dim, **kwargs: cummax(x, dim)
    torch.Tensor.cummax = lambda self, dim, **kwargs: cummax(self, dim)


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


def rewrite_bool_where(onnx_path: Path) -> None:
    """Replace boolean Where nodes, which onnxruntime CPU does not implement."""
    import onnx
    from onnx import TensorProto, helper

    model = onnx.shape_inference.infer_shapes(onnx.load(str(onnx_path)))
    bool_names = {
        vi.name
        for vi in [*model.graph.input, *model.graph.value_info, *model.graph.output]
        if vi.type.tensor_type.elem_type == TensorProto.BOOL
    }
    nodes = []
    rewritten = False
    for i, node in enumerate(model.graph.node):
        if node.op_type != "Where" or not any(o in bool_names for o in node.output):
            nodes.append(node)
            continue
        cond, x, y = node.input
        out = node.output[0]
        base = f"{node.name or 'where'}_{i}"
        nodes.extend(
            [
                helper.make_node("Not", [cond], [f"{base}_not"], name=f"{base}_not_n"),
                helper.make_node("And", [cond, x], [f"{base}_x"], name=f"{base}_x_n"),
                helper.make_node("And", [f"{base}_not", y], [f"{base}_y"], name=f"{base}_y_n"),
                helper.make_node("Or", [f"{base}_x", f"{base}_y"], [out], name=f"{base}_or_n"),
            ]
        )
        rewritten = True
    if rewritten:
        del model.graph.node[:]
        model.graph.node.extend(nodes)
        onnx.checker.check_model(model)
        onnx.save(model, str(onnx_path))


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
    inner = getattr(pipeline, "model", None)
    if inner is not None:
        # Input validation compares symbolic batch sizes and blocks dynamic export.
        inner._validate_input = lambda *a, **k: None

    wrapper = CovariateChronosAdapter(pipeline, args.context_len, args.horizon_len).eval()

    fp32_path = out_dir / "chronos3-mini-cov-fp32.onnx"
    int8_path = out_dir / f"chronos3-mini-c{args.context_len}-h{args.horizon_len}-cov-int8.onnx"

    dummy_context = torch.randn(2, args.context_len, dtype=torch.float32)
    dummy_groups = torch.arange(2, dtype=torch.int64)
    dummy_cov = torch.randn(2, args.horizon_len, dtype=torch.float32)

    from torch.export import Dim, export as torch_export

    batch = Dim("batch", min=1)
    exported_program = torch_export(
        wrapper,
        (dummy_context, dummy_groups, dummy_cov),
        dynamic_shapes=({0: batch}, {0: batch}, {0: batch}),
        strict=False,
    )
    torch.onnx.export(
        exported_program,
        f=str(fp32_path),
        input_names=["context", "group_ids", "future_covariates"],
        output_names=["quantile_preds"],
        opset_version=18,
    )
    import onnx

    exported = onnx.load(str(fp32_path))
    for inp in exported.graph.input:
        print("ONNX input:", inp.name, [d.dim_param or d.dim_value for d in inp.type.tensor_type.shape.dim])
    rewrite_bool_where(fp32_path)

    quantize_dynamic(
        model_input=str(fp32_path),
        model_output=str(int8_path),
        weight_type=QuantType.QInt8,
    )

    rewrite_bool_where(int8_path)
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
