# -*- coding: utf-8 -*-
"""설치 확인: PyTorch 버전, GPU 인식, 간단한 행렬 곱 속도"""
import time
import torch

print("  PyTorch", torch.__version__, "| CUDA", torch.version.cuda)
if not torch.cuda.is_available():
    print("  ❌ GPU를 못 찾았어. 그래픽 드라이버를 최신으로 업데이트한 뒤 다시 실행해줘.")
    raise SystemExit(1)
name = torch.cuda.get_device_name(0)
mem = torch.cuda.get_device_properties(0).total_memory / 1024**3
print(f"  ✅ GPU: {name} ({mem:.1f} GB)")
x = torch.randn(4096, 4096, device="cuda")
torch.cuda.synchronize()
t = time.time()
for _ in range(20):
    y = x @ x
torch.cuda.synchronize()
dt = time.time() - t
print(f"  행렬 곱 20번: {dt:.3f}초 (약 {20 * 2 * 4096**3 / dt / 1e12:.1f} TFLOPS)")
