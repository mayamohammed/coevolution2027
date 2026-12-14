from pathlib import Path
import json, sys, xml.etree.ElementTree as ET
root=Path(sys.argv[1])
repo=Path(__file__).resolve().parents[2]
cases=[]
xmi='http://www.omg.org/XMI'
def wrap(*parts):
    return f'<xmi:XMI xmlns:xmi="{xmi}" xmi:version="2.0">'+''.join(parts)+'</xmi:XMI>'
def item(ns,cls,attr,children=''):
    return f'<m:{cls} xmlns:m="{ns}" xmlns:xmi="{xmi}" {attr}>{children}</m:{cls}>'
def add(group, id, title, xml, change=None, error=None):
    folder=root/group
    (folder/'input').mkdir(parents=True,exist_ok=True)
    (folder/'expected').mkdir(exist_ok=True)
    filename=f'{id:02d}.xmi'
    (folder/'input'/filename).write_text(xml)
    if not error:
        node=ET.fromstring(xml)
        if change: change(node)
        ET.ElementTree(node).write(folder/'expected'/filename, encoding='unicode')
    cases.append(dict(group=group,id=id,title=title,file=filename,error=error))
def at(node, tag):
    return (e for e in node.iter() if e.tag.rsplit('}',1)[-1]==tag)
def set_status(node):
    for order in at(node,'orders'): order.set('status','')
def rename(node):
    for patient in at(node,'Patient'):
        if 'nom' in patient.attrib: patient.set('nomClient',patient.attrib.pop('nom'))
def remove(node):
    for flight in at(node,'Flight'):
        for field in ('oldField','legacyCode'): flight.attrib.pop(field,None)
hospital='http://example.org/hospital'
def customer(id,orders='',name='Client'):
    return item(hospital,'Customer',f'id="{id}" name="{name}"',orders)
def order(id,products='',extra=''):
    return f'<orders orderNumber="{id}" total="25.75" {extra}>{products}</orders>'
def product(id,label='Produit'):
    return f'<products sku="{id}" label="{label}" unitPrice="25.75"/>'
add('hospital',1,'Accents, arabe, entités XML et décimales',customer('C1',order('O1',product('P1','Câble &amp; محوّل')),'Amélie'),set_status)
add('hospital',2,'Deux commandes avec quantités de produits différentes',customer('C2',order('O2',product('P2')+product('P3'))+order('O3')),set_status)
add('hospital',3,'Plusieurs objets racine et identifiants XMI',wrap(item(hospital,'Customer','xmi:id="a" id="C3"',order('O4',product('P4'))),item(hospital,'Customer','xmi:id="b" id="C4"')),set_status)
add('hospital',4,'Charge de 100 clients et 300 commandes',wrap(*(customer(f'C{i}', ''.join(order(f'O{i}-{j}',product(f'P{i}-{j}')) for j in range(3))) for i in range(100))),set_status)
add('hospital',5,'Date, notation scientifique et champs facultatifs',customer('C5',order('O5','<products sku="P5" unitPrice="1.0E3"/>','date="2026-11-27T12:00:00.000Z"')),set_status)
add('hospital',6,'Espace de noms venant d’un autre schéma',item('http://www.example.org/hospital','Customer','id="C6"',order('O6')),error='Invalid V1')
add('hospital',7,'Attribut inconnu dans une commande imbriquée',customer('C7',order('O7',product('P7'),'invented="yes"')),error='Invalid V1')
add('hospital',8,'XML tronqué après plusieurs objets valides',wrap(customer('C8',order('O8'))).removesuffix('</xmi:XMI>'),error='Invalid V1')
patient='http://patient/1.0'
pt=lambda attrs:item(patient,'Patient',attrs)
doctor=lambda attrs:item(patient,'Doctor',attrs)
add('rename',9,'Renommage qualifié avec conservation des valeurs Unicode',pt('nom="مريم &amp; Zoé" ddn="2000-01-01"'),rename)
add('rename',10,'Attribut facultatif absent et plusieurs patients',wrap(pt('xmi:id="p1" ddn="2000-01-01"'),pt('xmi:id="p2" nom="Rania"')),rename)
add('rename',11,'Renommage limité à Patient malgré Doctor.nom homonyme',wrap(pt('nom="Sara"'),doctor('nom="Dr. Amine"')),rename)
flight='http://flight/1.0'
fl=lambda attrs:item(flight,'Flight',attrs)
add('remove',12,'Suppression de deux attributs et conservation du numéro de vol',fl('flightNumber="AT123" departure="Rabat" oldField="retired" legacyCode="4"'),remove)
add('remove',13,'Suppression sur plusieurs racines avec attributs facultatifs',wrap(fl('xmi:id="f1" flightNumber="AT124" oldField="x"'),fl('xmi:id="f2" departure="Fès" legacyCode="8"'),fl('xmi:id="f3" flightNumber="AT125"')),remove)
add('remove',14,'Entier invalide dans un attribut qui allait être supprimé',fl('flightNumber="AT126" legacyCode="inconnu"'),error='Invalid V1')
sensor='http://sensor/1.0'
sen=lambda attrs:item(sensor,'Sensor',attrs)
add('type',15,'Chaînes convertibles en doubles et booléens dans un lot d’objets',wrap(sen('xmi:id="s1" value="-12.5" active="true"'),sen('xmi:id="s2" value="1.25E2" active="false"')))
add('type',16,'Chaîne non convertible en double',sen('value="inconnu" active="true"'),error='Invalid V2')
add('type',17,'Chaîne non convertible en booléen sans perte silencieuse',sen('value="12.5" active="peut-être"'),error='Invalid V2')
project='http://project/1.0'
pr=lambda attrs:item(project,'Project',attrs)
per=lambda id,name:item(project,'Person',f'xmi:id="{id}" name="{name}"')
add('bounds',18,'Deux projets référencent le même membre par identifiant',wrap(pr('name="Alpha" members="p1"'),pr('name="Beta" members="p1"'),per('p1','Yasmine')))
add('bounds',19,'Référence devenue obligatoire et absente en V1',wrap(pr('name="Sans membre"'),per('p1','Yasmine')),error='Invalid V2')
add('bounds',20,'Référence pendante vers un identifiant inexistant',wrap(pr('name="Lien cassé" members="p9"'),per('p1','Yasmine')),error='Invalid V1')
source=repo/'data/synthetic/rename_attribute/metamodels/rename_attribute_v1.ecore'
payload=source.read_text()
doc='<eClassifiers xsi:type="ecore:EClass" name="Doctor"><eStructuralFeatures xsi:type="ecore:EAttribute" name="nom" eType="ecore:EDataType http://www.eclipse.org/emf/2002/Ecore#//EString"/></eClassifiers>'
(root/'rename'/'v1.ecore').write_text(payload.replace('</ecore:EPackage>',doc+'</ecore:EPackage>'))
(root/'rename'/'v2.ecore').write_text(payload.replace('name="nom"','name="nomClient"').replace('</ecore:EPackage>',doc+'</ecore:EPackage>'))
# Additional acceptance cases use small, purpose-built Ecore pairs.
recipe_ns = "urn:coevolution:recipe"
ecore_ns = "http://www.eclipse.org/emf/2002/Ecore"


def recipe_class(name, body="", parents=""):
    inheritance = f' eSuperTypes="{parents}"' if parents else ""
    start = f'<eClassifiers xsi:type="ecore:EClass" name="{name}"{inheritance}'
    return start + (f">{body}</eClassifiers>" if body else "/>")


def recipe_attribute(name):
    return f'<eStructuralFeatures xsi:type="ecore:EAttribute" name="{name}" eType="ecore:EDataType {ecore_ns}#//EString"/>'


def recipe_reference(name, target, bounds=""):
    return f'<eStructuralFeatures xsi:type="ecore:EReference" name="{name}" eType="#//{target}" {bounds}/>'


def recipe_schema(group, source, target):
    start = f'<ecore:EPackage xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xmlns:ecore="{ecore_ns}" name="recipe" nsPrefix="r" nsURI="{recipe_ns}">'
    for version, declarations in (("v1", source), ("v2", target)):
        (root / group / (version + ".ecore")).write_text(start + "".join(declarations) + "</ecore:EPackage>")


def recipe_item(name, attributes="", children=""):
    return item(recipe_ns, name, attributes, children)


identifier = recipe_attribute("identifier")
base_empty = recipe_class("Base")
base_with_id = recipe_class("Base", identifier)
record_empty = recipe_class("Record", parents="#//Base")
record_with_id = recipe_class("Record", identifier, "#//Base")
add("pull_up", 21, "Attribut remonté dans la superclasse, valeur préservée",
    recipe_item("Record", 'identifier="REC-21"'))
recipe_schema("pull_up", [base_empty, record_with_id], [base_with_id, record_empty])
add("push_down", 22, "Attribut descendu dans la sous-classe, valeur préservée",
    recipe_item("Record", 'identifier="REC-22"'))
add("push_down", 23, "Attribut descendu sans destination sur une instance de la superclasse",
    recipe_item("Base", 'identifier="BASE-23"'), error="Expected one destination")
recipe_schema("push_down", [base_with_id, record_empty], [base_empty, record_with_id])

parts = recipe_reference("parts", "Part", 'containment="true" upperBound="-1"')
def move_to_part(model):
    model.find("parts").set("identifier", model.attrib.pop("identifier"))

add("move_to_child", 24, "Déplacement entre objets reliés par containment",
    recipe_item("Assembly", 'identifier="PART-24"', "<parts/>"), move_to_part)
add("move_to_child", 25, "Deux destinations de déplacement possibles, rejet sans perte",
    recipe_item("Assembly", 'identifier="PART-25"', "<parts/><parts/>"), error="Expected one destination")
recipe_schema("move_to_child", [recipe_class("Assembly", identifier + parts), recipe_class("Part")],
              [recipe_class("Assembly", parts), recipe_class("Part", identifier)])

people = [recipe_class("Person"), recipe_class("Worker", parents="#//Person")]
assignment_v1 = recipe_reference("assignee", "Person") + recipe_reference("obsolete", "Person")
assignment_v2 = recipe_reference("assignee", "Worker", 'lowerBound="1" upperBound="-1"')
def drop_old_link(model):
    model[0].attrib.pop("obsolete")

add("reference_target", 26, "Cible affinée et cardinalité étendue, identifiant du lien conservé",
    wrap(recipe_item("Task", 'assignee="w1" obsolete="other"'), recipe_item("Worker", 'xmi:id="w1"'),
         recipe_item("Person", 'xmi:id="other"')), drop_old_link)
add("reference_target", 27, "Cible existante incompatible avec la nouvelle référence",
    wrap(recipe_item("Task", 'assignee="p1"'), recipe_item("Person", 'xmi:id="p1"')), error="Invalid V2")
recipe_schema("reference_target", people + [recipe_class("Task", assignment_v1)],
              people + [recipe_class("Task", assignment_v2)])

add("superclass", 28, "Remplacement de superclasse, champ local conservé",
    recipe_item("Record", 'identifier="REC-28"'))
recipe_schema("superclass",
              [recipe_class("BaseA"), recipe_class("BaseB"), recipe_class("Record", identifier, "#//BaseA")],
              [recipe_class("BaseA"), recipe_class("BaseB"), recipe_class("Record", identifier, "#//BaseB")])

# One namespace change plus two case-only renames that previously crossed.
new_ns = recipe_ns + ":v2"
def change_identity(node):
    node.tag = "{" + new_ns + "}Person"
    for old, new in (("firstname", "firstName"), ("lastname", "lastName")):
        node.set(new, node.attrib.pop(old))

add("identity", 29, "Changement de casse et de namespace avec prénom et nom distincts",
    recipe_item("Person", 'firstname="John" lastname="Doe"'), change_identity)
recipe_schema("identity",
              [recipe_class("Person", recipe_attribute("firstname") + recipe_attribute("lastname"))],
              [recipe_class("Person", recipe_attribute("firstName") + recipe_attribute("lastName"))])
schema = root / "identity" / "v2.ecore"
schema.write_text(schema.read_text().replace(recipe_ns, new_ns))

for group, number in (("join", 30), ("missing_rule", 31)):
    def join_values(node):
        node.set("name", node.attrib.pop("firstName") + " " + node.attrib.pop("lastName"))
    add(group, number, "Fusion explicite" if group == "join" else "Fusion sans règle",
        recipe_item("Person", 'firstName="Jane" lastName="Doe"'), join_values,
        error=None if group == "join" else "Value mapping required")
    recipe_schema(group, [recipe_class("Person", recipe_attribute("firstName") + recipe_attribute("lastName"))],
                  [recipe_class("Person", recipe_attribute("name"))])
(root / "join" / "v1.ecore-to-v2.ecore.rules").write_text("join Person name firstName lastName\n")

# Two equally named classes in sibling packages. Only deep.Item evolves.
nested_old, nested_new = "urn:nested:old", "urn:nested:new"
other_ns = "urn:nested:other"
def nested_expected(node):
    node[0].tag = "{" + nested_new + "}Item"
    node[0].set("firstName", node[0].attrib.pop("firstname"))
add("nested", 32, "Sous-paquet imbriqué avec homonyme et changement de namespace",
    wrap(item(nested_old, "Item", 'firstname="Amina"'), item(other_ns, "Item", 'firstname="Samir"')),
    nested_expected)
for version, uri, field in (("v1", nested_old, "firstname"), ("v2", nested_new, "firstName")):
    source = f"""<ecore:EPackage xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
      xmlns:ecore="{ecore_ns}" name="root" nsURI="urn:nested:root" nsPrefix="r">
      <eSubpackages name="outer" nsURI="urn:nested:outer" nsPrefix="outer">
        <eSubpackages name="deep" nsURI="{uri}" nsPrefix="deep">
          {recipe_class("Item", recipe_attribute(field))}
        </eSubpackages>
      </eSubpackages>
      <eSubpackages name="other" nsURI="{other_ns}" nsPrefix="other">
        {recipe_class("Item", recipe_attribute("firstname"))}
      </eSubpackages>
    </ecore:EPackage>"""
    (root / "nested" / (version + ".ecore")).write_text(source)
add("nested_package", 33, "Ajout d’un sous-paquet avec référence vers une classe existante",
    recipe_item("Document", 'label="DOS-33"'))
base_schema = (f'<ecore:EPackage xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xmlns:ecore="{ecore_ns}"'
               f' name="recipe" nsPrefix="r" nsURI="{recipe_ns}">'
               + recipe_class("Document", recipe_attribute("label")))
new_package = ('<eSubpackages name="archive" nsURI="urn:nested:archive" nsPrefix="archive">'
               + recipe_class("Record", recipe_reference("document", "Document"))
               + '</eSubpackages>')
for version, extension in (("v1", ""), ("v2", new_package)):
    (root / "nested_package" / (version + ".ecore")).write_text(base_schema + extension + "</ecore:EPackage>")

(root/'scenarios.json').write_text(json.dumps(cases,ensure_ascii=False,indent=2))
