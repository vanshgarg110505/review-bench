package com.reviewbench.provider;

import com.reviewbench.common.error.ProviderException;
import com.reviewbench.common.error.ProviderException.Kind;
import java.io.StringReader;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

/** Hardened XML parsing for untrusted tool output: no DTDs, no external entities, no entity expansion (XXE, billion laughs). */
final class XmlSupport {

    private XmlSupport() {}

    static Document parse(String xml) {
        if (xml == null || xml.isBlank()) {
            throw new ProviderException(Kind.MALFORMED, "Tool produced no output");
        }
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            return f.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        } catch (Exception e) {
            throw new ProviderException(Kind.MALFORMED, "Tool output is not valid XML");
        }
    }
}
