import sys 
from pathlib import Path 
sys .path .insert (0 ,str (Path (__file__ ).resolve ().parent .parent ))

import numpy as np 
import joblib 
import json 
import warnings
import re
from sklearn .ensemble import RandomForestClassifier 
from sklearn .preprocessing import LabelEncoder 
from sklearn.metrics import classification_report, accuracy_score, f1_score
from sklearn.utils.class_weight import compute_sample_weight
from sklearn.model_selection import GroupShuffleSplit
from xgboost import XGBClassifier 
from config import (
DATASET_ALL,
MODELS_ML_DIR ,REPORTS_DIR ,read_csv 
)

warnings .filterwarnings ("ignore")

MODELS_ML_DIR .mkdir (parents =True ,exist_ok =True )
REPORTS_DIR .mkdir (parents =True ,exist_ok =True )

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

print ("="*55 )
print ("  ENTRAINEMENT ML")
print ("="*55 )

def source_group(pair_id):
    original = re.sub(r"^augmented_\d+_.+?_from_", "", pair_id)
    version_pair = re.search(r"(?:^|__)([^_].*?)_v\d+__to__", original)
    if version_pair:
        return version_pair.group(1).split("__")[-1]
    return re.sub(r"__[0-9a-f]{7,40}__[0-9a-f]{7,40}$", "", original)


def split_dataset(full):
    groups = full["pair_id"].map(source_group)
    labels = set(full["label"])
    outer = GroupShuffleSplit(n_splits=64, test_size=0.15, random_state=42)
    for remaining, test in outer.split(full, groups=groups):
        candidates = full.iloc[remaining]
        candidate_groups = groups.iloc[remaining]
        if set(full.iloc[test]["label"]) != labels:
            continue
        inner = GroupShuffleSplit(n_splits=64, test_size=0.15 / 0.85, random_state=43)
        for train, validation in inner.split(candidates, groups=candidate_groups):
            parts = (candidates.iloc[train].copy(), candidates.iloc[validation].copy(), full.iloc[test].copy())
            if all(set(part["label"]) == labels for part in parts):
                return parts
    raise ValueError("Could not split source groups while retaining all classes in each dataset")


train_df, val_df, test_df = split_dataset(read_csv(DATASET_ALL))
split_groups = [set(frame["pair_id"].map(source_group)) for frame in (train_df, val_df, test_df)]
assert not any(split_groups[i] & split_groups[j] for i, j in ((0, 1), (0, 2), (1, 2)))

train_df [FEATURES ]=train_df [FEATURES ].fillna (0 )
val_df [FEATURES ]=val_df [FEATURES ].fillna (0 )
test_df [FEATURES ]=test_df [FEATURES ].fillna (0 )

print (f"  Train : {len(train_df)} paires")
print (f"  Val   : {len(val_df)}   paires")
print (f"  Test  : {len(test_df)}  paires")
print ("="*55 )

feat_cols =[c for c in FEATURES if c in train_df .columns ]

X_train =train_df [feat_cols ]
y_train =train_df ["label"]
X_val =val_df [feat_cols ]
y_val =val_df ["label"]

le =LabelEncoder ()
le .fit (y_train )
y_train_enc =le .transform (y_train )
y_val_enc =le .transform (y_val )

known =set (le .classes_ )
test_df =test_df [test_df ["label"].isin (known )].copy ()
X_test =test_df [feat_cols ]
y_test_enc =le .transform (test_df ["label"])

joblib .dump (le ,MODELS_ML_DIR /"label_encoder.pkl")
print (f"Classes ({len(le.classes_)}) : {list(le.classes_)}")

print ("\n"+"="*55 )
print ("  MODELE 1 - Random Forest")
print ("="*55 )

rf =RandomForestClassifier (
n_estimators =200 ,max_depth =None ,
min_samples_split =2 ,min_samples_leaf =1 ,
random_state =42 ,n_jobs =-1 
)
sample_weights = compute_sample_weight("balanced", y_train_enc)
rf.fit(X_train, y_train_enc, sample_weight=sample_weights)
rf_val_macro = f1_score(y_val_enc, rf.predict(X_val), average="macro", zero_division=0)
rf_val_acc =accuracy_score (y_val_enc ,rf .predict (X_val ))
rf_test_acc =accuracy_score (y_test_enc ,rf .predict (X_test ))
print (f"  Val  accuracy : {rf_val_acc*100:.1f}%")
print (f"  Test accuracy : {rf_test_acc*100:.1f}%")
joblib .dump (rf ,MODELS_ML_DIR /"random_forest.pkl")

print ("\n"+"="*55 )
print ("  MODELE 2 - XGBoost")
print ("="*55 )

xgb_model =XGBClassifier (
n_estimators =200 ,max_depth =6 ,learning_rate =0.1 ,
subsample =0.8 ,colsample_bytree =0.8 ,
random_state =42 ,eval_metric ="mlogloss",verbosity =0 
)
xgb_model.fit(X_train, y_train_enc, sample_weight=sample_weights,
              eval_set=[(X_val, y_val_enc)], verbose=False)
xgb_val_macro = f1_score(y_val_enc, xgb_model.predict(X_val), average="macro", zero_division=0)
xgb_val_acc =accuracy_score (y_val_enc ,xgb_model .predict (X_val ))
xgb_test_acc =accuracy_score (y_test_enc ,xgb_model .predict (X_test ))
print (f"  Val  accuracy : {xgb_val_acc*100:.1f}%")
print (f"  Test accuracy : {xgb_test_acc*100:.1f}%")
joblib .dump (xgb_model ,MODELS_ML_DIR /"xgboost.pkl")

best_name ="random_forest"if rf_val_macro >= xgb_val_macro else "xgboost"
best_model =rf if rf_val_macro >= xgb_val_macro else xgb_model
best_acc = rf_test_acc if best_name == "random_forest" else xgb_test_acc
joblib .dump (best_model ,MODELS_ML_DIR /"best_model.pkl")

print ("\n"+"="*55 )
print (f"  MEILLEUR MODELE : {best_name.upper()}")
print (f"  Test accuracy   : {best_acc*100:.1f}%")
print ("="*55 )

y_pred =best_model .predict (X_test )
train_vectors = set(X_train.itertuples(index=False, name=None))
novel = [vector not in train_vectors for vector in X_test.itertuples(index=False, name=None)]
novel_expected = y_test_enc[novel]
novel_predicted = y_pred[novel]
novel_test = {
    "rows": int(sum(novel)),
    "distinct_vectors": len({vector for vector, is_novel in
                             zip(X_test.itertuples(index=False, name=None), novel) if is_novel}),
    "accuracy": float(accuracy_score(novel_expected, novel_predicted)) if any(novel) else None,
    "macro_f1": float(f1_score(novel_expected, novel_predicted,
                              average="macro", zero_division=0)) if any(novel) else None,
    "label_support": {str(name): int((novel_expected == idx).sum())
                      for idx, name in enumerate(le.classes_)},
}
labels_present =sorted (set (y_test_enc )|set (y_pred ))
report =classification_report (
y_test_enc ,y_pred ,
labels =labels_present ,
target_names =le .classes_ [labels_present ],
output_dict =True 
)
print (classification_report (
y_test_enc ,y_pred ,
labels =labels_present ,
target_names =le .classes_ [labels_present ]
))

fi =sorted (zip (feat_cols ,best_model .feature_importances_ ),
key =lambda x :x [1 ],reverse =True )
print ("  FEATURE IMPORTANCE (Top 10) :")
for i ,(feat ,imp )in enumerate (fi [:10 ]):
    print (f"  {i+1:2}. {feat:<35} {imp:.4f}")

result ={
"best_model":best_name ,
"random_forest_val":round (rf_val_acc ,4 ),
"random_forest_test":round (rf_test_acc ,4 ),
"xgboost_val":round (xgb_val_acc ,4 ),
"xgboost_test":round (xgb_test_acc ,4 ),
"best_test_accuracy":round (best_acc ,4 ),
"nb_classes":len (le .classes_ ),
"split_method":"grouped_by_source_family",
"source_groups":dict(zip(("train", "validation", "test"), map(len, split_groups))),
"selection_metric":"validation_macro_f1",
"random_forest_val_macro_f1":round(rf_val_macro, 4),
"xgboost_val_macro_f1":round(xgb_val_macro, 4),
"test_novel_vectors":novel_test,
"test_seen_vector_rows":len(X_test) - novel_test["rows"],
"class_weighting":"balanced",
"nb_train":len (X_train ),
"nb_val":len (X_val ),
"nb_test":len (X_test ),
"feature_importance":{f :round (float (v ),4 )for f ,v in fi },
"classification_report":report 
}

rp =REPORTS_DIR /"train_report.json"
with open (rp ,"w",encoding ="utf-8")as f :
    json .dump (result ,f ,indent =2 )

print ("\n"+"="*55 )
print (f"  Models  : {MODELS_ML_DIR}")
print (f"  Report  : {rp}")
print ("="*55 )
