package com.cantte.cetus.ubl;

import com.cantte.cetus.ubl.model.Ns;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * An extension the equivalent documents write as one group of alternating Name and Value elements, with no
 * prefix. Built as DOM, since JAXB cannot bind two interleaved elements of the same type.
 */
final class NameValueExtension {

    private final Document document;
    private final Element root;
    private final Element group;

    NameValueExtension(String rootName, String groupName) {
        document = newDocument();
        root = document.createElementNS(Ns.INVOICE, rootName);
        group = document.createElementNS(Ns.INVOICE, groupName);
        root.appendChild(group);
    }

    NameValueExtension add(String name, String value) {
        append("Name", name);
        append("Value", value);
        return this;
    }

    Element element() {
        return root;
    }

    private void append(String tag, String text) {
        Element element = document.createElementNS(Ns.INVOICE, tag);
        element.setTextContent(text);
        group.appendChild(element);
    }

    private static Document newDocument() {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            return factory.newDocumentBuilder().newDocument();
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("No XML parser available", e);
        }
    }
}
