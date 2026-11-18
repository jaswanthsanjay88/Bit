---
name: python-ml
description: Python data science, PyTorch model inference, GGUF/LLM utilities, dataset preparation, and on-device execution in PRoot.
category: machine-learning
---

# Python & Machine Learning Workflow Guide

## When to Use
- Writing and running Python scripts, data processing pipelines, or ML inference in the Linux PRoot workspace.
- Loading, quantizing, or evaluating GGUF models, embeddings, or ONNX runtimes.
- Implementing feature extraction, text tokenization, embeddings computation, or vector math.
- Debugging Python package installations (`pip`, `venv`, wheel compilation) on ARM64 Linux.

## When NOT to Use
- Pure Android native code (Kotlin/Java) without a Python interpreter dependency.
- High-performance real-time UI animations or Jetpack Compose components.
- Direct C++ llama.cpp compilation without Python scripting (use `native-cpp-jni`).

## Step-by-Step Procedure
1. **Environment Setup & Verification**:
   - Ensure Python 3 and pip are provisioned in the PRoot workspace (`python3 --version`, `pip3 --version`).
   - Create a dedicated virtual environment if isolating dependencies: `python3 -m venv .venv && source .venv/bin/activate`.
   - Install required packages using pre-built wheels whenever possible: `pip install --no-cache-dir torch numpy pandas`.
2. **Model Loading & Device Awareness**:
   - Check available RAM and CPU cores before allocating tensors. On mobile devices, respect memory limits (<4GB available typical).
   - Use quantized formats (e.g. 4-bit / 8-bit GGUF, int8 ONNX) to fit mobile memory budgets.
   - For PyTorch, set thread limits appropriately: `torch.set_num_threads(4)`.
3. **Reproducible Pipelines**:
   - Structure scripts with `argparse` or CLI options for reproducible command-line invocation.
   - Use deterministic seeds (`random.seed()`, `np.random.seed()`, `torch.manual_seed()`).
   - Save intermediate outputs and checkpoints to disk with atomic file writes.
4. **Execution & Metric Logging**:
   - Execute scripts through `workspace_shell` or terminal runner.
   - Print structured stdout/stderr with evaluation metrics (e.g. loss, latency, accuracy, memory usage).

## Common Pitfalls
- **Out of Memory (OOM) Kills**: Loading unquantized fp16/fp32 large models triggers the Android LowMemoryKiller (LMK) immediately. Always profile memory first.
- **Missing Build Tools on Alpine/Debian**: Compiling C-extension wheels from source fails if `build-essential` or `gcc` is missing. Stick to pure-Python or binary wheels.
- **Unbuffered Output**: Python buffers stdout by default when not attached to a TTY. Use `python3 -u script.py` or set `PYTHONUNBUFFERED=1` to see live streaming logs.

## Verification Step
Run the Python script and verify exit code 0 and valid outputs:
```bash
python3 -u -c "import torch; print('PyTorch version:', torch.__version__, 'Threads:', torch.get_num_threads())"
```
Ensure output displays the expected version without segmentation faults.
