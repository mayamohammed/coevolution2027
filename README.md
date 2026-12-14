# Metamodel Coevolution Tool

## Lancement Linux

Prérequis pour la configuration testée sur Linux x86-64 : JDK 17 ou supérieur, Maven, Python 3.13 avec `venv`, `curl` et un bureau graphique.

Depuis la racine du dépôt :

```bash
./scripts/linux/run.sh
```

Sur Linux et Windows, JavaFX démarre automatiquement l’API locale à l’ouverture. Au premier
lancement, le démarrage prépare l’environnement Python et entraîne le modèle en
arrière-plan. L’indicateur « API · Online » apparaît lorsque le modèle est prêt.
Le modèle et le journal `api.log` sont stockés dans `.runtime/`. À la fermeture,
JavaFX arrête le serveur qu’il a démarré. Une API déjà disponible à l’adresse
configurée est réutilisée. Pour choisir un autre port, lancez
`COEVOLUTION_PORT=5001 ./scripts/linux/run.sh`.

### Lancement sous Windows

Depuis la racine du projet, lancez `scripts\windows\run.cmd`. Cette version
du lanceur utilise un JDK 17 ou supérieur, Maven et Python 3.12 ou 3.13 x64 accessibles
dans le `PATH`. Le premier lancement télécharge les dépendances nécessaires.
JavaFX lance ensuite l’API automatiquement à chaque ouverture.

## Parcours de démonstration

Chargez `data/domains/hospital/metamodels/hospital_v1.ecore` et
`hospital_v2.ecore`, puis cliquez sur **Run Analysis**. **Run Migration** simule la
migration du métamodèle en Java et compare le résultat à la V2.
**Migrate XMI V1 to V2** applique la migration Java aux instances d'un dossier
et vérifie chaque instance avec EMF. Le dossier
`data/transformations/xmi/examples` contient une instance V1 de démonstration.

**Vue graphique** affiche les classes, les références et l’héritage pour les deux
versions Ecore. **Voir le code Ecore** ouvre les deux fichiers en lecture seule.

La recette couvre les remontées et descentes d’attributs dans la hiérarchie ainsi
que leur déplacement vers un objet directement contenu ou conteneur, avec une
destination unique. Un déplacement ambigu avec des données est rejeté. Pour les
références retypées, la migration conserve les liens existants compatibles.
EMF rejette les cibles incompatibles et les cardinalités non satisfaites.

Les classes des sous-paquets sont identifiées par leur chemin relatif, par
exemple `outer.deep.Item`. Deux classes `Item` situées dans des paquets
différents sont comparées séparément. La simulation Ecore traite ces actions
avec EMF. La migration XMI met à jour les espaces de noms correspondants et
valide la sortie avec le métamodèle cible. Dans les fichiers `.rules`, utilisez
également le chemin qualifié pour une classe située dans un sous-paquet.

### Exécuter la transformation ATL hospital

La règle ATL dédiée aux instances `Customer`, `Order` et `Product` s'exécute
aussi avec le moteur EMFTVM. Pour compiler et exécuter ce module depuis la racine :

```bash
mvn -f java/pom.xml -pl migrator -am install
mvn -f java/migrator/pom.xml org.codehaus.mojo:exec-maven-plugin:3.6.3:java \
  -Dexec.mainClass=com.coevolution.migrator.AtlMigratorRunner \
  '-Dexec.args=HospitalXmiV1ToV2 data/transformations/xmi data/domains/hospital/metamodels/hospital_v1.ecore data/domains/hospital/metamodels/hospital_v2.ecore data/transformations/xmi/examples/client-simple.xmi .runtime/hospital-atl-v2.xmi HospitalV1 HospitalV2 --compile' \
  -Dexec.cleanupDaemonThreads=false
```

Le lanceur ATL valide l'instance source et l'instance produite. La transformation
conserve les données existantes. Les nouveaux champs facultatifs restent vides tant
qu'une règle métier ne fixe pas leur valeur. La génération ATL générique depuis
l'interface reste une aide à la migration du métamodèle.

## Évaluation du classifieur

`python/ml/train.py` répartit les lignes de `features_all.csv` par famille source
déduite de `pair_id`. Les variantes augmentées d'une famille suivent le même
ensemble. Les classes sont pondérées pendant l'entraînement. Le modèle est choisi sur le
F1 macro en validation, puis évalué sur le test. Le rapport
`.runtime/reports/train_report.json` indique aussi les résultats sur les
vecteurs de test absents de l'entraînement et le nombre d'exemples par classe
dans ce sous-ensemble.
Ce découpage mesure la généralisation entre groupes identifiables dans ce CSV.
Il ne mesure pas la performance sur un corpus externe.

## Tests de régression

Depuis la racine du dépôt, lancez :

```bash
./scripts/linux/test-regression.sh
```

Cette commande compile Java, exécute les 28 scénarios XMI, réentraîne le modèle
dans un environnement isolé et vérifie les 12 requêtes Flask. Le test JavaFX
enchaîne l'analyse Ecore, la prédiction, la migration et l'affichage des deux arbres
XMI. Il fournit directement le dossier de test à JavaFX pour éviter de piloter
la boîte de dialogue native. Les rapports restent dans le dossier temporaire
affiché par la commande.

Sur une machine sans bureau graphique, passez `--without-gui` pour exécuter les
tests du moteur XMI et de l'API.

## Ancien relevé PowerShell du dataset

```powershell
cd C:\Users\maya mohammed\ecli\model-metamodel-coevolution5\java\collector

$repos_pairs    = (Get-ChildItem "dataset_repos\pairs"   -Directory).Count
$domains_pairs  = (Get-ChildItem "dataset_domains\pairs" -Directory).Count
$synth_pairs    = (Get-ChildItem "dataset_synth\pairs"   -Directory -ErrorAction SilentlyContinue).Count

$repos_aug      = (Get-ChildItem "..\augmentation\augmented_repos"   -Directory -ErrorAction SilentlyContinue).Count
$domains_aug    = (Get-ChildItem "..\augmentation\augmented_domains" -Directory -ErrorAction SilentlyContinue).Count
$synth_aug      = (Get-ChildItem "..\augmentation\augmented_synth"   -Directory -ErrorAction SilentlyContinue).Count

$total_orig     = $repos_pairs + $domains_pairs + $synth_pairs
$total_aug      = $repos_aug + $domains_aug + $synth_aug
$total          = $total_orig + $total_aug

$size_repos     = [math]::Round((Get-ChildItem "dataset_repos\pairs"   -Recurse | Measure-Object -Property Length -Sum).Sum / 1MB, 2)
$size_domains   = [math]::Round((Get-ChildItem "dataset_domains\pairs" -Recurse | Measure-Object -Property Length -Sum).Sum / 1MB, 2)

Write-Host "==================================================="
Write-Host "  DATASET ORIGINAL"
Write-Host "---------------------------------------------------"
Write-Host "  Repos   pairs : $repos_pairs"
Write-Host "  Domains pairs : $domains_pairs"
Write-Host "  Synth   pairs : $synth_pairs"
Write-Host "  Sous-total    : $total_orig"
Write-Host "==================================================="
Write-Host "  DATASET AUGMENTE"
Write-Host "---------------------------------------------------"
Write-Host "  Repos   aug   : $repos_aug"
Write-Host "  Domains aug   : $domains_aug"
Write-Host "  Synth   aug   : $synth_aug"
Write-Host "  Sous-total    : $total_aug"
Write-Host "==================================================="
Write-Host "  TAILLES"
Write-Host "---------------------------------------------------"
Write-Host "  dataset_repos   : $size_repos MB"
Write-Host "  dataset_domains : $size_domains MB"
Write-Host "==================================================="
Write-Host "  TOTAL DATASET   : $total PAIRES"
Write-Host "==================================================="


```

### Règles métier pour la migration des instances XMI

Pour migrer de `v1.ecore` vers `v2.ecore`, placer le fichier texte UTF-8
`v1.ecore-to-v2.ecore.rules` dans le dossier de `v2.ecore`. Adapter les deux
noms au nom exact des métamodèles sélectionnés. Le bouton de migration XMI
charge ces règles à chaque exécution. Le rapport indique le fichier XMI
concerné quand une décision métier manque.

Exemple PersonList pour passer directement de V1 à V4

```text
subtype Person gender MALE Male
subtype Person gender FEMALE Female
join Person name firstname lastname
```

Chaque ligne `subtype` associe une valeur source à une classe concrète de V2.
Une valeur absente prend la valeur par défaut déclarée par Ecore.
La ligne `join` écrit dans `name` les attributs sources dans l’ordre indiqué,
avec une espace entre les valeurs. Pour V3 vers V4, la règle correspondante est
`join Person name firstName lastName`. Les noms sont sensibles à la casse.
Ces règles s’appliquent au moteur XMI de l’application.
