package com.coevolution.gui;

import javafx.scene.control.TreeItem;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.nio.file.Path;

record XmiPreview(TreeItem<String> source, TreeItem<String> target) {
    static TreeItem<String> readTree(Path path) {
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            var root = factory.newDocumentBuilder().parse(path.toFile()).getDocumentElement();
            var tree = new TreeItem<>(path.getFileName().toString());
            tree.getChildren().add(toItem(root));
            tree.setExpanded(true);
            return tree;
        } catch (IOException | SAXException | ParserConfigurationException ex) {
            return message("Preview unavailable", ex.getMessage());
        }
    }

    static TreeItem<String> rejected(String reason) {
        return message("No migrated file", reason);
    }

    private static TreeItem<String> message(String title, String detail) {
        var item = new TreeItem<>(title);
        if (detail != null && !detail.isBlank()) item.getChildren().add(new TreeItem<>(detail));
        item.setExpanded(true);
        return item;
    }

    private static TreeItem<String> toItem(Element element) {
        var item = new TreeItem<>(element.getTagName());
        var attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            var attribute = attributes.item(i);
            if (!XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attribute.getNamespaceURI())) {
                item.getChildren().add(new TreeItem<>(attribute.getNodeName()
                        + " = \"" + attribute.getNodeValue() + "\""));
            }
        }
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element childElement) {
                item.getChildren().add(toItem(childElement));
            } else if ((child.getNodeType() == Node.TEXT_NODE || child.getNodeType() == Node.CDATA_SECTION_NODE)
                    && !child.getNodeValue().isBlank()) {
                item.getChildren().add(new TreeItem<>(child.getNodeValue().strip()));
            }
        }
        item.setExpanded(true);
        return item;
    }
}
