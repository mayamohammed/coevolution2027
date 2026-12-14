import sys 
from pathlib import Path 
sys .path .insert (0 ,str (Path (__file__ ).resolve ().parent .parent ))
import json
import math
import joblib 
import pandas as pd
from flask import Flask ,request ,jsonify 
from config import MODELS_ML_DIR ,REPORTS_DIR ,FLASK_HOST ,FLASK_PORT 

print ("[API] Chargement du modele...")
model =joblib .load (MODELS_ML_DIR /"best_model.pkl")
encoder =joblib .load (MODELS_ML_DIR /"label_encoder.pkl")

with open (REPORTS_DIR /"train_report.json","r")as f :
    report =json .load (f )

print (f"[API] Modele  : {report['best_model']}")
print (f"[API] Accuracy: {report['best_test_accuracy']*100:.1f}%")
print (f"[API] Classes : {len(encoder.classes_)}")

FEATURES =[
"nb_classes_v1","nb_classes_v2","delta_classes",
"nb_added_classes","nb_removed_classes",
"nb_attributes_v1","nb_attributes_v2","delta_attributes",
"nb_added_attributes","nb_removed_attributes","nb_type_changes",
"nb_references_v1","nb_references_v2","delta_references",
"nb_added_references","nb_removed_references",
"nb_multiplicity_changes","nb_containment_changes",
"nb_abstract_changes","nb_supertype_changes","nsuri_changed"
]

app =Flask (__name__ )

@app .route ("/health",methods =["GET"])
def health ():
    return jsonify ({
    "status":"OK",
    "model":report ["best_model"],
    "accuracy":report ["best_test_accuracy"],
    "classes":len (encoder .classes_ )
    }),200 

@app .route ("/model/info",methods =["GET"])
def model_info ():
    return jsonify ({
    "best_model":report ["best_model"],
    "random_forest_test":report .get ("random_forest_test"),
    "xgboost_test":report .get ("xgboost_test"),
    "best_test_accuracy":report ["best_test_accuracy"],
    "test_novel_vectors":report.get("test_novel_vectors"),
    "selection_metric":report.get("selection_metric"),
    "nb_train":report ["nb_train"],
    "nb_val":report ["nb_val"],
    "nb_test":report ["nb_test"],
    "nb_classes":report ["nb_classes"],
    "classes":list (encoder .classes_ ),
    "features":FEATURES ,
    "top_features":list (report ["feature_importance"].items ())[:5 ]
    }),200 

def feature_values(payload):
    if not isinstance(payload, dict):
        raise ValueError("Expected a JSON object")
    if "features" in payload:
        values = payload["features"]
        if not isinstance(values, list) or len(values) != len(FEATURES):
            raise ValueError(f"Expected {len(FEATURES)} features in order")
    else:
        missing = [name for name in FEATURES if name not in payload]
        if missing:
            raise ValueError("Missing features: " + ", ".join(missing))
        values = [payload[name] for name in FEATURES]
    numbers = []
    for name, value in zip(FEATURES, values):
        try:
            if isinstance(value, bool):
                raise ValueError
            number = float(value)
            if not math.isfinite(number) or abs(number) > 3.4e38:
                raise ValueError
        except (TypeError, ValueError, OverflowError):
            raise ValueError(f"{name} must be a finite number") from None
        numbers.append(number)
    return numbers


def predict_rows(rows):
    frame = pd.DataFrame(rows, columns=FEATURES)
    probabilities = model.predict_proba(frame)
    results = []
    for scores in probabilities:
        ranked = sorted(range(len(scores)), key=lambda index: (-scores[index], index))[:3]
        top3 = [
            {"label": encoder.classes_[int(model.classes_[index])],
             "confidence": round(float(scores[index]), 4)}
            for index in ranked
        ]
        results.append({
            "prediction": top3[0]["label"],
            "confidence": top3[0]["confidence"],
            "top3": top3,
        })
    return results


@app.post("/predict")
def predict():
    try:
        values = feature_values(request.get_json(silent=True))
    except ValueError as ex:
        return jsonify(error=str(ex)), 400

    result, = predict_rows([values])
    result["features_received"] = dict(zip(FEATURES, values))
    return jsonify(result)


@app.post("/predict/batch")
def predict_batch():
    payload = request.get_json(silent=True)
    pairs = payload.get("pairs") if isinstance(payload, dict) else None
    if not isinstance(pairs, list) or not pairs:
        return jsonify(error="pairs must be a non-empty array"), 400

    rows = []
    for index, pair in enumerate(pairs):
        try:
            rows.append(feature_values(pair))
        except ValueError as ex:
            return jsonify(error=str(ex), index=index), 400

    results = predict_rows(rows)
    for index, result in enumerate(results):
        result["index"] = index
    return jsonify(total=len(results), results=results)

if __name__ =="__main__":
    print (f"\n[API] Demarrage sur http://{FLASK_HOST}:{FLASK_PORT}")
    print (f"[API]   GET  /health")
    print (f"[API]   GET  /model/info")
    print (f"[API]   POST /predict")
    print (f"[API]   POST /predict/batch")
    app .run (host =FLASK_HOST ,port =FLASK_PORT ,debug =False )
