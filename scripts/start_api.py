"""Prepare the project-local Python environment and start Flask."""
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import venv

ROOT = Path(__file__).resolve().parent.parent


def fingerprint(*paths):
    return "\n".join(hashlib.sha256(path.read_bytes()).hexdigest() for path in paths)


def is_current(stamp, expected):
    return stamp.is_file() and stamp.read_text(encoding="utf-8") == expected


def main():
    os.chdir(ROOT)
    runtime = Path(os.environ.get("COEVOLUTION_RUNTIME_DIR") or ROOT / ".runtime").resolve()
    os.environ["COEVOLUTION_RUNTIME_DIR"] = str(runtime)
    os.environ.setdefault("OMP_NUM_THREADS", "4")
    os.environ.setdefault("OPENBLAS_NUM_THREADS", "4")

    environment = runtime / "venv"
    windows = os.name == "nt"
    interpreter = environment / ("Scripts/python.exe" if windows else "bin/python")
    if not interpreter.is_file():
        venv.create(environment, with_pip=True)

    requirements = Path("python/requirements-app.txt")
    dependency_stamp = environment / "requirements-installed"
    dependency_hash = fingerprint(requirements)
    if not is_current(dependency_stamp, dependency_hash):
        subprocess.run([interpreter, "-m", "pip", "install", "--no-compile", "-r", requirements], check=True)
        dependency_stamp.write_text(dependency_hash, encoding="utf-8")

    training_stamp = runtime / "training-inputs"
    training_hash = fingerprint(Path("python/config.py"), Path("python/ml/train.py"),
                                requirements, Path("data/ml_final/features_all.csv"))
    outputs = ("models/best_model.pkl", "models/label_encoder.pkl", "reports/train_report.json")
    if not is_current(training_stamp, training_hash) or not all((runtime / name).is_file() for name in outputs):
        subprocess.run([interpreter, "python/ml/train.py"], check=True)
        training_stamp.write_text(training_hash, encoding="utf-8")

    command = [str(interpreter), "-u", "python/api/app.py"]
    if windows:
        return subprocess.call(command)
    os.execv(interpreter, command)


if __name__ == "__main__":
    sys.exit(main())
