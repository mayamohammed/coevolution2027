package com.coevolution.migrator;

import com.coevolution.core.EcoreNames;

import com.coevolution.migrator.TransformationGenerator.MigrationPlan;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.TimeUnit;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class XmiTransformationRunnerDynamic {

    private static final Pattern RENAME_ATTRIBUTE = Pattern.compile(
            "RENAME\\s+ATTRIBUTE\\s+(?:([\\w.]+)::)?(\\w+)\\s*->\\s*(?:[\\w.]+::)?(\\w+)",
            Pattern.CASE_INSENSITIVE);
    private static final String XMI_NAMESPACE = "http://www.omg.org/XMI";

    private final String outputDirPath;
    private String dataDir;
    private final File v1Ecore;
    private final File v2Ecore;
    private final EcoreModelIndex v1Index;
    private final EcoreModelIndex v2Index;

    public XmiTransformationRunnerDynamic(String outputDirPath, File v1Ecore, File v2Ecore) throws Exception {
        this.outputDirPath = outputDirPath;
        this.v1Ecore = v1Ecore;
        this.v2Ecore = v2Ecore;
        this.v1Index = new EcoreModelIndex(v1Ecore);
        this.v2Index = new EcoreModelIndex(v2Ecore);
        new File(outputDirPath).mkdirs();
    }

    public void setDataDir(String dataDir) {
        this.dataDir = dataDir;
    }

    public XmiMigrationResult run(MigrationPlan plan, List<File> xmiFiles) throws Exception {
        XmiMigrationResult result = new XmiMigrationResult();
        result.outputDir = outputDirPath;
        result.total = xmiFiles.size();

        List<String> renameAttrActions = new ArrayList<>();
        List<String> renameClassActions = new ArrayList<>();
        List<String> deleteActions = new ArrayList<>();
        List<String> addAttrActions = new ArrayList<>();
        List<String> addRefActions = new ArrayList<>();
        List<String> otherActions = new ArrayList<>();

        for (String action : plan.getActions()) {
            if (action == null || action.isBlank()) continue;
            String up = action.toUpperCase().trim();

            if (up.startsWith("RENAME ATTRIBUTE")) renameAttrActions.add(action);
            else if (up.startsWith("RENAME CLASS")) renameClassActions.add(action);
            else if (up.startsWith("DELETE") || up.startsWith("REMOVE")) deleteActions.add(action);
            else if (up.startsWith("ADD ATTRIBUTE")) addAttrActions.add(action);
            else if (up.startsWith("ADD REFERENCE")) addRefActions.add(action);
            else otherActions.add(action);
        }

        var moves = AttributeMoves.infer(plan.getActions(), v1Index, v2Index);
        var businessRules = XmiValueRules.load(v1Ecore, v2Ecore);

        XmiConformanceValidator validator = new XmiConformanceValidator();
        var destinationCounts = new java.util.HashMap<Path, Integer>();
        for (File input : xmiFiles) {
            Path destination = Path.of(outputDirPath, buildOutputName(input.getName())).toAbsolutePath().normalize();
            destinationCounts.merge(destination, 1, Integer::sum);
        }
        long totalDuration = 0;
        for (File xmiFile : xmiFiles) {
            long started = System.nanoTime();
            File out = null;
            Path staged = null;
            String error = null;
            try {
                File resolved = resolveXmiFile(xmiFile);
                if (resolved == null || !resolved.isFile()) {
                    throw new IOException("Source XMI not found");
                }
                out = new File(outputDirPath, buildOutputName(resolved.getName()));
                if (destinationCounts.get(out.toPath().toAbsolutePath().normalize()) > 1) {
                    throw new IOException("Multiple inputs map to the same output: " + out.getName());
                }
                var sourceValidation = validator.validateFile(resolved, v1Ecore);
                if (!sourceValidation.valid) {
                    throw new IOException("Invalid V1: " + String.join("; ", sourceValidation.errors));
                }

                Document doc = parseXml(resolved);

                Map<Element, EClass> sourceTypes = indexSourceTypes(doc);
                businessRules.apply(sourceTypes, v1Index, v2Index, moves, addAttrActions, deleteActions);
                AttributeMoves.apply(moves, sourceTypes, v2Index);

                for (String action : renameAttrActions) applyRenameAttribute(sourceTypes, action);
                for (String action : addAttrActions) applyAddAttribute(sourceTypes, action, moves);
                for (String action : addRefActions) applyAddReference(doc, action);
                for (String action : deleteActions) deleteFeature(sourceTypes, action, moves);
                for (String action : renameClassActions) applyRenameClass(doc, action);
                for (String action : otherActions) applyOtherAction(doc, action);

                var namespaces = new java.util.HashMap<String, String>();
                collectNamespaceChanges(v1Index.getRootPackage(), v2Index.getRootPackage(), namespaces);
                updateNsUriInDom(doc, namespaces);

                staged = Files.createTempFile(out.toPath().toAbsolutePath().getParent(), ".migration-", ".xmi");
                writeDocument(doc, staged.toFile());

                var targetValidation = validator.validateFile(staged.toFile(), v2Ecore);
                if (!targetValidation.valid) {
                    throw new IOException("Invalid V2: " + String.join("; ", targetValidation.errors));
                }
                Files.move(staged, out.toPath(), StandardCopyOption.REPLACE_EXISTING);
                result.success++;

            } catch (Exception ex) {
                result.failed++;
                error = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                System.err.println("[XMI-DYN] FAILED: " + xmiFile.getName() + " - " + error);
            } finally {
                if (staged != null) {
                    try {
                        Files.deleteIfExists(staged);
                    } catch (IOException ex) {
                        System.err.println("[XMI-DYN] Could not remove temporary output: " + staged);
                    }
                }
            }
            long duration = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            totalDuration += duration;
            result.fileResults.add(new XmiMigrationResult.FileResult(
                    xmiFile.getName(), error == null ? out.getName() : "", error == null, error, duration));
        }
        if (result.total > 0) result.avgDurationMs = totalDuration / result.total;

        return result;
    }

    private void collectNamespaceChanges(EPackage source, EPackage target, Map<String, String> changes) {
        if (source.getNsURI() != null && target.getNsURI() != null
                && !source.getNsURI().equals(target.getNsURI())) {
            changes.put(source.getNsURI(), target.getNsURI());
        }
        for (EPackage child : source.getESubpackages()) {
            target.getESubpackages().stream().filter(p -> java.util.Objects.equals(p.getName(), child.getName()))
                    .findFirst().ifPresent(p -> collectNamespaceChanges(child, p, changes));
        }
    }

    private void updateNsUriInDom(Document doc, Map<String, String> changes) {
        if (changes.isEmpty()) return;
        NodeList nodes = doc.getElementsByTagName("*");
        List<Element> elements = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) elements.add((Element) nodes.item(i));
        for (Element el : elements) {
            if (changes.containsKey(el.getNamespaceURI())) {
                el = (Element) doc.renameNode(el, changes.get(el.getNamespaceURI()), el.getNodeName());
            }
            List<Node> attributes = new ArrayList<>();
            for (int i = 0; i < el.getAttributes().getLength(); i++) attributes.add(el.getAttributes().item(i));
            for (Node attr : attributes) {
                if (changes.containsKey(attr.getNamespaceURI())) {
                    doc.renameNode(attr, changes.get(attr.getNamespaceURI()), attr.getNodeName());
                } else if (XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attr.getNamespaceURI())
                        && changes.containsKey(attr.getNodeValue())) {
                    attr.setNodeValue(changes.get(attr.getNodeValue()));
                } else if (XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI.equals(attr.getNamespaceURI())
                        && "schemaLocation".equals(attr.getLocalName())) {
                    String[] pairs = attr.getNodeValue().trim().split("\\s+");
                    for (int j = 0; j + 1 < pairs.length; j += 2) {
                        pairs[j] = changes.getOrDefault(pairs[j], pairs[j]);
                    }
                    attr.setNodeValue(String.join(" ", pairs));
                }
            }
        }
    }

    private Map<Element, EClass> indexSourceTypes(Document doc) {
        Map<Element, EClass> types = new IdentityHashMap<>();
        NodeList elements = doc.getElementsByTagName("*");
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            EClass parentType = types.get(element.getParentNode());
            types.put(element, sourceType(element, parentType));
        }
        return types;
    }

    private EClass sourceType(Element element, EClass parentType) {
        String type = element.getAttributeNS(XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI, "type");
        if (type.isEmpty()) type = element.getAttributeNS(XMI_NAMESPACE, "type");
        if (!type.isEmpty()) {
            int separator = type.indexOf(':');
            String prefix = separator < 0 ? null : type.substring(0, separator);
            String name = type.substring(separator + 1);
            return lookupSourceClass(v1Index.getRootPackage(), element.lookupNamespaceURI(prefix), name);
        }

        String name = element.getLocalName();
        if (parentType != null) {
            var feature = parentType.getEStructuralFeature(name);
            if (feature instanceof EReference && ((EReference) feature).isContainment()) {
                return ((EReference) feature).getEReferenceType();
            }
            return null;
        }
        return lookupSourceClass(v1Index.getRootPackage(), element.getNamespaceURI(), name);
    }

    private EClass lookupSourceClass(EPackage pkg, String namespace, String name) {
        if (namespace != null && namespace.equals(pkg.getNsURI())) {
            var classifier = pkg.getEClassifier(name);
            return classifier instanceof EClass ? (EClass) classifier : null;
        }
        for (EPackage child : pkg.getESubpackages()) {
            EClass match = lookupSourceClass(child, namespace, name);
            if (match != null) return match;
        }
        return null;
    }

    private void applyRenameAttribute(Map<Element, EClass> sourceTypes, String action) {
        Matcher match = RENAME_ATTRIBUTE.matcher(action);
        if (!match.find()) return;

        String owner = match.group(1);
        String oldName = match.group(2);
        String newName = match.group(3);
        if (oldName.equals(newName)) return;

        for (var entry : sourceTypes.entrySet()) {
            Element element = entry.getKey();
            EClass type = entry.getValue();
            if (AttributeMoves.readValue(element, oldName) == null) continue;
            if (owner != null) {
                var feature = type == null ? null : type.getEStructuralFeature(oldName);
                if (!(feature instanceof EAttribute)
                        || !owner.equals(EcoreNames.classifier(feature.getEContainingClass()))) continue;
            }

            if (AttributeMoves.readValue(element, newName) != null) {
                throw new IllegalArgumentException("Rename target already populated: " + newName);
            }
            if (element.hasAttribute(oldName)) {
                element.setAttribute(newName, element.getAttribute(oldName));
                element.removeAttribute(oldName);
            }
            for (Node child = element.getFirstChild(); child != null; ) {
                Node next = child.getNextSibling();
                if (child instanceof Element && child.getNamespaceURI() == null && oldName.equals(child.getLocalName())) {
                    element.getOwnerDocument().renameNode(child, null, newName);
                }
                child = next;
            }
        }
    }

    private void applyAddAttribute(Map<Element, EClass> types, String action, List<AttributeMoves.Move> moves) {
        Pattern p = Pattern.compile(
                "ADD\\s+ATTRIBUTE\\s+([\\w.]+)::(\\w+)",
                Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(action);
        if (!m.find()) return;

        String cls = m.group(1).trim();
        String attr = m.group(2).trim();

        if (moves.stream().anyMatch(move -> move.matchesTarget(cls + "::" + attr))) return;
        for (var entry : types.entrySet()) {
            EClass before = entry.getValue();
            if (before == null) continue;
            EAttribute feature = AttributeMoves.attribute(v2Index.getEClass(EcoreNames.classifier(before)), attr);
            if (feature == null || !cls.equals(EcoreNames.classifier(feature.getEContainingClass()))
                    || feature.isDerived() || feature.isMany() || feature.getDefaultValueLiteral() != null
                    || !"EString".equals(feature.getEType().getName())) continue;
            Element el = entry.getKey();
            if (AttributeMoves.readValue(el, attr) == null) el.setAttribute(attr, "");
        }
    }

    private void applyAddReference(Document doc, String action) {
        System.out.println("[XMI-DYN] ADD REFERENCE skipped: " + action);
    }

    private void deleteFeature(Map<Element, EClass> sourceTypes, String action, List<AttributeMoves.Move> moves) {
        var match = Pattern.compile("(?:DELETE|REMOVE)\\s+(ATTRIBUTE|REFERENCE)\\s+([\\w.]+)::(\\w+)").matcher(action);
        if (!match.find()) return;
        boolean attribute = "ATTRIBUTE".equals(match.group(1));
        String owner = match.group(2);
        String name = match.group(3);
        if (attribute && moves.stream().anyMatch(move -> move.sourceKey().equals(owner + "::" + name))) return;

        for (var entry : sourceTypes.entrySet()) {
            if (entry.getValue() == null) continue;
            var feature = entry.getValue().getEStructuralFeature(name);
            if (feature == null || !owner.equals(EcoreNames.classifier(feature.getEContainingClass()))
                    || (feature instanceof EAttribute) != attribute) continue;
            Element element = entry.getKey();
            element.removeAttribute(name);
            for (Node child = element.getFirstChild(); child != null; ) {
                Node next = child.getNextSibling();
                if (child instanceof Element && name.equals(child.getLocalName())) element.removeChild(child);
                child = next;
            }
        }
    }

    private void applyRenameClass(Document doc, String action) {
        Pattern p = Pattern.compile(
                "RENAME\\s+CLASS\\s+(\\w+)\\s*->\\s*(\\w+)",
                Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(action);
        if (!m.find()) return;

        String oldClass = m.group(1).trim();
        String newClass = m.group(2).trim();

        List<Element> toRename = new ArrayList<>();
        NodeList all = doc.getElementsByTagName("*");

        for (int i = 0; i < all.getLength(); i++) {
            if (!(all.item(i) instanceof Element)) continue;
            Element el = (Element) all.item(i);
            String local = el.getLocalName() != null ? el.getLocalName() : el.getTagName();
            String simple = local.contains(":") ? local.substring(local.indexOf(':') + 1) : local;
            if (simple.equalsIgnoreCase(oldClass)) {
                toRename.add(el);
            }
        }

        for (Element oldEl : toRename) {
            String nsUri = oldEl.getNamespaceURI();
            String prefix = oldEl.getPrefix();
            String qName = (prefix != null ? prefix + ":" : "") + newClass;

            Element newEl = nsUri != null
                    ? doc.createElementNS(nsUri, qName)
                    : doc.createElement(newClass);

            NamedNodeMap attrs = oldEl.getAttributes();
            for (int i = 0; i < attrs.getLength(); i++) {
                Node a = attrs.item(i);
                if (a.getNamespaceURI() != null) {
                    newEl.setAttributeNS(a.getNamespaceURI(), a.getNodeName(), a.getNodeValue());
                } else {
                    newEl.setAttribute(a.getNodeName(), a.getNodeValue());
                }
            }

            while (oldEl.getFirstChild() != null) {
                newEl.appendChild(oldEl.getFirstChild());
            }

            oldEl.getParentNode().replaceChild(newEl, oldEl);
        }
    }

    private void applyOtherAction(Document doc, String action) {
        System.out.println("[XMI-DYN] OTHER action skipped: " + action);
    }

    private Document parseXml(File file) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        try {
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Exception ignored) {
        }

        DocumentBuilder db = dbf.newDocumentBuilder();
        return db.parse(file);
    }

    private void writeDocument(Document doc, File outFile) throws Exception {
        TransformerFactory tf = TransformerFactory.newInstance();
        try {
            tf.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        } catch (Exception ignored) {
        }
        try {
            tf.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        } catch (Exception ignored) {
        }

        Transformer transformer = tf.newTransformer();
        transformer.setOutputProperty(OutputKeys.INDENT, "yes");
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transformer.setOutputProperty(OutputKeys.METHOD, "xml");
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");

        try {
            transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
        } catch (Exception ignored) {
        }

        try (OutputStream os = new FileOutputStream(outFile);
             Writer writer = new OutputStreamWriter(os, StandardCharsets.UTF_8)) {
            transformer.transform(new DOMSource(doc), new StreamResult(writer));
        }
    }

    private String buildOutputName(String inputName) {
        if (inputName.endsWith("_v1.xmi")) {
            return inputName.replace("_v1.xmi", "_v2.xmi");
        }
        if (inputName.endsWith(".xmi")) {
            return inputName.substring(0, inputName.length() - 4) + "_v2.xmi";
        }
        return inputName + "_v2.xmi";
    }

    private File resolveXmiFile(File xmiFile) {
        if (xmiFile.exists()) return xmiFile;

        if (dataDir != null) {
            File c = new File(dataDir, xmiFile.getName());
            if (c.exists()) return c;
        }

        return xmiFile;
    }
}

