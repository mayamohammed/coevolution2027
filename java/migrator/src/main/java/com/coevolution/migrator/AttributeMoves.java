package com.coevolution.migrator;

import com.coevolution.core.EcoreNames;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

final class AttributeMoves {
    private static final Pattern DELETE = Pattern.compile("(?:DELETE|REMOVE) ATTRIBUTE ([\\w.]+)::(\\w+)");
    private static final Pattern ADD = Pattern.compile("ADD ATTRIBUTE ([\\w.]+)::(\\w+)");

    private AttributeMoves() {}

    static List<Move> infer(List<String> actions, EcoreModelIndex source, EcoreModelIndex target) {
        List<Move> moves = new ArrayList<>();
        for (String action : actions) {
            var deletion = DELETE.matcher(action);
            if (!deletion.find()) continue;
            String from = deletion.group(1);
            String name = deletion.group(2);
            EAttribute oldFeature = attribute(source.getEClass(from), name);
            if (oldFeature == null || oldFeature.isMany()) continue;

            List<String> candidates = new ArrayList<>();
            for (String addition : actions) {
                var added = ADD.matcher(addition);
                if (!added.find() || !name.equals(added.group(2)) || from.equals(added.group(1))) continue;
                String to = added.group(1);
                EAttribute newFeature = attribute(target.getEClass(to), name);
                if (newFeature != null && !newFeature.isMany()
                        && oldFeature.getEType().getName().equals(newFeature.getEType().getName())
                        && (related(source, from, to) || related(target, from, to))) {
                    candidates.add(to);
                }
            }
            if (!candidates.isEmpty()) moves.add(new Move(from, name, candidates));
        }
        return moves;
    }

    private static boolean related(EcoreModelIndex model, String from, String to) {
        EClass first = model.getEClass(from);
        EClass second = model.getEClass(to);
        return first != null && second != null && (first.isSuperTypeOf(second)
                || second.isSuperTypeOf(first) || contains(first, second) || contains(second, first));
    }

    private static boolean contains(EClass owner, EClass child) {
        return owner.getEAllContainments().stream().anyMatch(ref -> ref.getEReferenceType().isSuperTypeOf(child)
                || child.isSuperTypeOf(ref.getEReferenceType()));
    }

    static EAttribute attribute(EClass type, String name) {
        if (type == null) return null;
        var feature = type.getEStructuralFeature(name);
        return feature instanceof EAttribute ? (EAttribute) feature : null;
    }

    static void apply(List<Move> moves, Map<Element, EClass> sourceTypes, EcoreModelIndex target) throws IOException {
        for (Move move : moves) {
            for (var entry : sourceTypes.entrySet()) {
                EAttribute original = attribute(entry.getValue(), move.name);
                if (original == null || !move.from.equals(EcoreNames.classifier(original.getEContainingClass()))) continue;
                Element source = entry.getKey();
                Node value = readValue(source, move.name);
                if (value == null) continue;

                if (move.targets.size() != 1) throw new IOException("Ambiguous attribute move " + move.sourceKey());
                String owner = move.targets.get(0);
                if (accepts(target, entry.getValue(), owner, move.name)) continue;

                List<Element> destinations = new ArrayList<>();
                if (source.getParentNode() instanceof Element) {
                    Element parent = (Element) source.getParentNode();
                    if (accepts(target, sourceTypes.get(parent), owner, move.name)) destinations.add(parent);
                }
                for (Node node = source.getFirstChild(); node != null; node = node.getNextSibling()) {
                    if (node instanceof Element && accepts(target, sourceTypes.get(node), owner, move.name)) {
                        destinations.add((Element) node);
                    }
                }
                if (destinations.size() != 1) {
                    throw new IOException("Expected one destination for " + move.sourceKey()
                            + " → " + owner + "::" + move.name + ", found " + destinations.size());
                }
                Element destination = destinations.get(0);
                String text = value.getTextContent();
                Node existing = readValue(destination, move.name);
                if (existing != null && !existing.getTextContent().equals(text)) {
                    throw new IOException("Conflicting values for moved attribute " + owner + "::" + move.name);
                }
                destination.setAttribute(move.name, text);
                if (value.getNodeType() == Node.ATTRIBUTE_NODE) source.removeAttribute(move.name);
                else source.removeChild(value);
            }
        }
    }

    static Node readValue(Element element, String name) {
        Node value = element.getAttributeNode(name);
        if (value != null) return value;
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element && name.equals(node.getLocalName())) return node;
        }
        return null;
    }

    private static boolean accepts(EcoreModelIndex target, EClass sourceType, String owner, String name) {
        EClass targetType = sourceType == null ? null : target.getEClass(EcoreNames.classifier(sourceType));
        EAttribute feature = attribute(targetType, name);
        return feature != null && owner.equals(EcoreNames.classifier(feature.getEContainingClass()));
    }

    static final class Move {
        final String from;
        final String name;
        final List<String> targets;

        Move(String from, String name, List<String> targets) {
            this.from = from;
            this.name = name;
            this.targets = targets;
        }

        String sourceKey() { return from + "::" + name; }

        boolean matchesTarget(String key) {
            return targets.stream().anyMatch(target -> key.equals(target + "::" + name));
        }
    }
}
