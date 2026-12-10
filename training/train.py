# -*- coding: utf-8 -*-
"""
냥코 화면 분류 모델 학습 (PC용)

사용법:
    python train.py nyanko_data_1210_1530.zip
    → model.onnx 생성 → 태블릿으로 옮겨서 앱의 '모델 불러오기'

여러 zip을 한 번에 넣어도 됨:
    python train.py data1.zip data2.zip
"""
import argparse
import glob
import os
import random
import shutil
import sys
import tempfile
import zipfile

import torch
import torch.nn as nn
from PIL import Image
from torch.utils.data import DataLoader, Dataset
from torchvision import models, transforms

# 앱(Dataset.kt)과 반드시 같은 순서
CLASSES = ["stage_select", "prebattle", "battle", "result", "other"]
NAMES = {"stage_select": "스테이지 선택", "prebattle": "출격 준비", "battle": "전투",
         "result": "결과", "other": "기타"}
SIZE = 224


class ScreenData(Dataset):
    def __init__(self, items, train):
        self.items = items
        aug = [transforms.RandomResizedCrop(SIZE, scale=(0.85, 1.0), ratio=(1.4, 1.8)),
               transforms.ColorJitter(0.25, 0.25, 0.2, 0.03)] if train else [transforms.Resize((SIZE, SIZE))]
        self.tf = transforms.Compose(aug + [transforms.Resize((SIZE, SIZE)), transforms.ToTensor()])

    def __len__(self):
        return len(self.items)

    def __getitem__(self, i):
        path, label = self.items[i]
        return self.tf(Image.open(path).convert("RGB")), label


class Deploy(nn.Module):
    """입력 0~1 RGB → ImageNet 정규화 → 모델 → softmax (앱은 그대로 넣기만 하면 됨)"""

    def __init__(self, net):
        super().__init__()
        self.net = net
        self.register_buffer("mean", torch.tensor([0.485, 0.456, 0.406]).view(1, 3, 1, 1))
        self.register_buffer("std", torch.tensor([0.229, 0.224, 0.225]).view(1, 3, 1, 1))

    def forward(self, x):
        return torch.softmax(self.net((x - self.mean) / self.std), dim=1)


def collect(zips, work):
    items = []
    for z in zips:
        with zipfile.ZipFile(z) as zf:
            zf.extractall(work)
    for idx, c in enumerate(CLASSES):
        d = os.path.join(work, c)
        if not os.path.isdir(d):
            continue
        for f in os.listdir(d):
            if f.lower().endswith((".jpg", ".jpeg", ".png")):
                items.append((os.path.join(d, f), idx))
    return items


def build(n_classes, pretrained=True):
    try:
        w = models.MobileNet_V2_Weights.DEFAULT if pretrained else None
        net = models.mobilenet_v2(weights=w)
    except Exception as e:  # 오프라인 등
        print("사전학습 가중치를 못 받아서 처음부터 학습:", e)
        net = models.mobilenet_v2(weights=None)
    net.classifier[1] = nn.Linear(net.last_channel, n_classes)
    return net


def export(net, out):
    model = Deploy(net).eval().cpu()
    dummy = torch.zeros(1, 3, SIZE, SIZE)
    kw = dict(input_names=["input"], output_names=["prob"], opset_version=12, do_constant_folding=True)
    try:
        torch.onnx.export(model, dummy, out, dynamo=False, **kw)
    except TypeError:  # 구버전 torch
        torch.onnx.export(model, dummy, out, **kw)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("zips", nargs="+", help="앱에서 내보낸 nyanko_data_*.zip")
    ap.add_argument("--epochs", type=int, default=8)
    ap.add_argument("--out", default="model.onnx")
    ap.add_argument("--no-pretrained", action="store_true")
    args = ap.parse_args()
    # 윈도우 cmd는 * 를 펼쳐주지 않으니 직접 처리
    zips = []
    for z in args.zips:
        zips += sorted(glob.glob(z)) if any(ch in z for ch in "*?") else [z]
    if not zips:
        sys.exit("zip 파일을 못 찾았어. 앱에서 내보낸 nyanko_data_*.zip 을 이 폴더에 넣어줘.")
    args.zips = zips

    work = tempfile.mkdtemp(prefix="nyanko_")
    try:
        items = collect(args.zips, work)
        if not items:
            sys.exit("이미지가 없어. 앱에서 내보낸 zip이 맞는지 확인해줘.")
        print("데이터:", "  ".join(f"{NAMES[c]} {sum(1 for _, l in items if l == i)}"
                                    for i, c in enumerate(CLASSES)))

        random.seed(0)
        random.shuffle(items)
        n_val = max(1, int(len(items) * 0.15))
        val, train = items[:n_val], items[n_val:]

        dev = "cuda" if torch.cuda.is_available() else "cpu"
        print("장치:", dev, torch.cuda.get_device_name(0) if dev == "cuda" else "")
        net = build(len(CLASSES), not args.no_pretrained).to(dev)

        # 클래스 불균형 보정
        counts = [max(1, sum(1 for _, l in train if l == i)) for i in range(len(CLASSES))]
        weight = torch.tensor([len(train) / (len(CLASSES) * c) for c in counts], dtype=torch.float32).to(dev)
        lossf = nn.CrossEntropyLoss(weight=weight)
        opt = torch.optim.AdamW(net.parameters(), lr=1e-3, weight_decay=1e-4)
        sched = torch.optim.lr_scheduler.CosineAnnealingLR(opt, T_max=args.epochs)

        tl = DataLoader(ScreenData(train, True), batch_size=32, shuffle=True, num_workers=0)
        vl = DataLoader(ScreenData(val, False), batch_size=64, num_workers=0)

        best, best_state = -1.0, None
        for ep in range(1, args.epochs + 1):
            net.train()
            total = 0.0
            for x, y in tl:
                x, y = x.to(dev), y.to(dev)
                opt.zero_grad()
                loss = lossf(net(x), y)
                loss.backward()
                opt.step()
                total += loss.item() * len(y)
            sched.step()

            net.eval()
            correct = 0
            confusion = [[0] * len(CLASSES) for _ in CLASSES]
            with torch.no_grad():
                for x, y in vl:
                    p = net(x.to(dev)).argmax(1).cpu()
                    correct += (p == y).sum().item()
                    for a, b in zip(y.tolist(), p.tolist()):
                        confusion[a][b] += 1
            acc = correct / len(val)
            print(f"[{ep}/{args.epochs}] loss {total / len(train):.3f}  검증 정확도 {acc * 100:.1f}%")
            if acc > best:
                best = acc
                best_state = {k: v.detach().cpu().clone() for k, v in net.state_dict().items()}

        net.load_state_dict(best_state)
        print("\n최고 검증 정확도: %.1f%%" % (best * 100))
        print("헷갈린 화면 (실제 → 예측):")
        for a in range(len(CLASSES)):
            for b in range(len(CLASSES)):
                if a != b and confusion[a][b]:
                    print(f"  {NAMES[CLASSES[a]]} → {NAMES[CLASSES[b]]}: {confusion[a][b]}장")

        export(net, args.out)
        print(f"\n✅ {args.out} 저장 완료 ({os.path.getsize(args.out) // 1024} KB)")
        print("태블릿으로 옮긴 뒤 앱 → 5. AI 화면 인식 → '모델 불러오기'")
    finally:
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    main()
