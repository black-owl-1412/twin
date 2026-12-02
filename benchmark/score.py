"""Scores the benchmark runs against benchmark/mrs/*/expected.json. Standard library only.

Two approaches are scored from the same replays:
- the model: the MR is flagged if any group is labelled probable_regression or unexplained;
- the no-LLM baseline: the MR is flagged if there is any difference at all.

An MR is scored correct when it is flagged exactly when it is a regression.
"""
import argparse
import json
from pathlib import Path


def load(path):
    return json.loads(Path(path).read_text())


def metrics(rows):
    regressions = [r for r in rows if r["truth"] == "regression"]
    intended = [r for r in rows if r["truth"] == "intended_change"]
    seconds = [r["seconds"] for r in rows]
    return {
        "mrs": len(rows),
        "regressions": len(regressions),
        "detectedByDiff": sum(r["groups"] > 0 for r in regressions),
        "correct": sum(r["correct"] for r in rows),
        "accuracy": round(sum(r["correct"] for r in rows) / len(rows), 3) if rows else None,
        "falseAlarms": sum(r["flagged"] for r in intended),
        "missedRegressions": sum(not r["flagged"] for r in regressions),
        "averageSecondsPerMr": round(sum(seconds) / len(seconds), 1) if seconds else None,
    }


def score(rows_by_mr, approach, prompt):
    rows = list(rows_by_mr)
    return {
        "approach": approach,
        "prompt": prompt,
        "tuning": metrics([r for r in rows if not r["heldout"]]),
        "heldout": metrics([r for r in rows if r["heldout"]]),
        "all": metrics(rows),
        "mrs": rows,
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--runs", required=True)
    parser.add_argument("--mrs", required=True)
    parser.add_argument("--model", required=True)
    parser.add_argument("--prompt", default="")
    args = parser.parse_args()

    model_dir = args.model.replace(":", "_").replace("/", "_")
    model_rows, baseline_rows = [], []
    for mr in sorted(p for p in Path(args.mrs).iterdir() if p.is_dir()):
        expected = load(mr / "expected.json")
        truth, heldout = expected["label"], expected["heldout"]
        replay_file = Path(args.runs) / mr.name / "replay.json"
        if not replay_file.exists():
            print(f"skipping {mr.name}: not replayed yet")
            continue
        replay = load(replay_file)
        is_regression = truth == "regression"

        flagged = len(replay["groups"]) > 0
        baseline_rows.append({
            "mr": mr.name, "truth": truth, "heldout": heldout, "groups": len(replay["groups"]),
            "differences": replay["differences"], "flagged": flagged, "correct": flagged == is_regression,
            "seconds": replay["replaySeconds"],
        })

        labelled_file = Path(args.runs) / mr.name / model_dir / "report.json"
        if labelled_file.exists():
            report = load(labelled_file)
            labels = {}
            for g in report["groups"]:
                labels[g["label"]] = labels.get(g["label"], 0) + 1
            flagged = report["verdict"] == "probable_regression"
            model_rows.append({
                "mr": mr.name, "truth": truth, "heldout": heldout, "groups": len(report["groups"]),
                "differences": report["differences"], "flagged": flagged, "correct": flagged == is_regression,
                "labels": labels, "seconds": round(report["replaySeconds"] + report["explainSeconds"], 1),
                "explainSeconds": report["explainSeconds"],
                "reasons": [g["reason"] for g in report["groups"]],
            })

    out = Path("results")
    out.mkdir(exist_ok=True)
    baseline = score(baseline_rows, "no-LLM baseline (every difference is a regression)", "")
    (out / "benchmark-baseline.json").write_text(json.dumps(baseline, indent=2) + "\n")
    print_summary(baseline)
    if model_rows:
        model = score(model_rows, args.model, args.prompt)
        (out / f"benchmark-{model_dir}.json").write_text(json.dumps(model, indent=2) + "\n")
        print_summary(model)


def print_summary(result):
    print(f"\n{result['approach']}" + (f" (prompt {result['prompt']})" if result["prompt"] else ""))
    for name in ("tuning", "heldout", "all"):
        m = result[name]
        if m["mrs"]:
            print(f"  {name:8} correct {m['correct']}/{m['mrs']}, false alarms {m['falseAlarms']}, "
                  f"missed regressions {m['missedRegressions']}, detected by diff {m['detectedByDiff']}/{m['regressions']}, "
                  f"{m['averageSecondsPerMr']} s per MR")


if __name__ == "__main__":
    main()
