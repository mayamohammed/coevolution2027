package com.coevolution.migrator;

import com.coevolution.core.EcoreNames;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import javax.xml.XMLConstants;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EEnumLiteral;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** Optional, ordered domain rules supplied beside the target metamodel. */
final class XmiValueRules {
    private final List<String[]> rules = new ArrayList<>();

    static XmiValueRules load(File source, File target) throws IOException {
        var result = new XmiValueRules();
        var path = target.toPath().resolveSibling(source.getName() + "-to-" + target.getName() + ".rules");
        if (!Files.exists(path)) return result;
        for (String line : Files.readAllLines(path)) {
            if (line.isBlank() || line.stripLeading().startsWith("#")) continue;
            String[] words = line.trim().split("\\s+");
            if (!(words[0].equals("join") && words.length >= 5
                    || words[0].equals("subtype") && words.length == 5)) {
                throw new IOException("Invalid migration rule in " + path + ": " + line);
            }
            result.rules.add(words);
        }
        return result;
    }

    void apply(Map<Element, EClass> types, EcoreModelIndex source, EcoreModelIndex target,
               List<AttributeMoves.Move> moves, List<String> additions, List<String> deletions) throws IOException {
        for (var entry : types.entrySet()) {
            EClass before = entry.getValue();
            if (before == null) continue;
            EClass after = target.getEClass(EcoreNames.classifier(before));
            if (after == null) continue;
            Element el = entry.getKey();
            var consumed = new ArrayList<String>();
            boolean subtypeSelected = false;
            for (String[] rule : rules) {
                EClass owner = source.getEClass(rule[1]);
                if (owner == null || !owner.isSuperTypeOf(before)) continue;
                if (rule[0].equals("join")) {
                    var values = new ArrayList<String>();
                    if (AttributeMoves.attribute(after, rule[2]) == null) throw new IOException("Unknown join target " + rule[2]);
                    for (String field : Arrays.copyOfRange(rule, 3, rule.length)) {
                        String value = read(el, before, field);
                        if (value != null) values.add(value);
                        consumed.add(field);
                    }
                    if (AttributeMoves.readValue(el, rule[2]) != null) throw new IOException("Join target already populated: " + rule[2]);
                    el.setAttribute(rule[2], String.join(" ", values));
                } else if (rule[3].equals(read(el, before, rule[2]))) {
                    if (subtypeSelected) throw new IOException("Multiple subtype rules match " + before.getName());
                    subtypeSelected = true;
                    EClass concrete = target.getEClass(rule[4]);
                    EClass base = target.getEClass(EcoreNames.classifier(before));
                    if (concrete == null || concrete.isAbstract() || !base.isSuperTypeOf(concrete)) {
                        throw new IOException("Invalid concrete target " + rule[4]);
                    }
                    after = concrete;
                    String ns = concrete.getEPackage().getNsURI();
                    String prefix = el.lookupPrefix(ns);
                    String sourceNamespace = before.getEPackage().getNsURI();
                    if (prefix == null && concrete.getEPackage() == base.getEPackage()) {
                        prefix = el.lookupPrefix(sourceNamespace);
                    }
                    if (prefix == null) {
                        prefix = "model";
                        while (el.lookupNamespaceURI(prefix) != null) prefix += "_";
                        el.setAttributeNS(XMLConstants.XMLNS_ATTRIBUTE_NS_URI, "xmlns:" + prefix, ns);
                    }
                    if (java.util.Objects.equals(sourceNamespace, el.getNamespaceURI())
                            && sourceNamespace != null) {
                        String oldPrefix = el.getPrefix();
                        el = (Element) el.getOwnerDocument().renameNode(el, ns,
                                oldPrefix == null ? concrete.getName() : oldPrefix + ":" + concrete.getName());
                    }
                    el.removeAttributeNS("http://www.omg.org/XMI", "type");
                    el.setAttributeNS(XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI, "xsi:type", prefix + ":" + concrete.getName());
                    consumed.add(rule[2]);
                }
            }
            if (after.isAbstract()) throw new IOException("Concrete subtype rule required for " + before.getName());
            for (EAttribute attr : before.getEAllAttributes()) {
                String name = attr.getName();
                String key = EcoreNames.classifier(attr.getEContainingClass()) + "::" + name;
                if (consumed.contains(name) || !hasAction(deletions, "ATTRIBUTE " + key)
                        || moves.stream().anyMatch(move -> move.sourceKey().equals(key))) continue;
                if (AttributeMoves.readValue(el, name) == null) continue;
                for (EAttribute added : after.getEAllAttributes()) {
                    String dest = EcoreNames.classifier(added.getEContainingClass()) + "::" + added.getName();
                    if (hasAction(additions, "ATTRIBUTE " + dest)) {
                        throw new IOException("Value mapping required for " + key + " before adding " + dest);
                    }
                }
            }
        }
    }

    private static boolean hasAction(List<String> actions, String feature) {
        return actions.stream().map(action -> action.split(" \\|", 2)[0].trim())
                .anyMatch(action -> action.endsWith(" " + feature));
    }

    private static String read(Element el, EClass owner, String field) throws IOException {
        EAttribute feature = AttributeMoves.attribute(owner, field);
        if (feature == null || feature.isMany()) throw new IOException("Expected single attribute " + owner.getName() + "::" + field);
        Node value = AttributeMoves.readValue(el, field);
        if (value != null) return value.getTextContent();
        Object fallback = feature.getDefaultValue();
        if (fallback instanceof EEnumLiteral) return ((EEnumLiteral) fallback).getLiteral();
        return fallback == null ? null : fallback.toString();
    }
}
