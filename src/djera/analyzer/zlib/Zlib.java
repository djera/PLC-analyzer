package djera.analyzer.zlib;

import java.io.ByteArrayInputStream;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public class Zlib {
    private static boolean isZlibHeader(byte[] data, int offset) {
        int cmf = data[offset] & 0xff;
        int flg = data[offset + 1] & 0xff;

        // CM=8 is DEFLATE, CINFO<=7 limits the window to 32 KiB, and
        // FCHECK requires the two-byte header to be divisible by 31.
        if ((cmf & 0x0f) != 8 || (cmf >>> 4) > 7
                || (((cmf << 8) | flg) % 31) != 0) {
            return false;
        }

        boolean usesDictionary = (flg & 0x20) != 0;
        return !usesDictionary || offset <= data.length - 6;
    }
    
    public static JsonNode tryDecodeCompressedXml(byte[] blob) {
        return tryDecodeCompressedXml(blob, null);
    }

    public static JsonNode tryDecodeCompressedXml(byte[] blob, Consumer<IllegalArgumentException> onInvalidArgument) {
        for (int offset = 0; offset <= blob.length - 2; offset++) {
            if (!isZlibHeader(blob, offset)) {
                continue;
            }

            byte[] xml = tryInflate(blob, offset, onInvalidArgument);
            if (xml == null) {
                continue;
            }

            JsonNode jsonValue = tryParseXml(xml, onInvalidArgument);
            if (jsonValue != null) {
                return jsonValue;
            }
        }
        return null;
    }
    
    private static byte[] tryInflate(byte[] data, int offset, Consumer<IllegalArgumentException> onInvalidArgument) {
        Inflater inflater = new Inflater();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];

        try {
            inflater.setInput(data, offset, data.length - offset);

            while (!inflater.finished()) {
                int count = inflater.inflate(buffer);
                if (count > 0) {
                    output.write(buffer, 0, count);
                    if (output.size() > 32 * 1024 * 1024) {
                        return null;
                    }
                    continue;
                }

                if (inflater.needsDictionary()) {
                    byte[] dictionary = ZlibDictionaries.get(inflater.getAdler());
                    if (dictionary == null) {
                        return null;
                    }
                    inflater.setDictionary(dictionary);
                } else if (inflater.needsInput()) {
                    return null;
                } else {
                    return null;
                }
            }

            return output.toByteArray();
        } catch (DataFormatException | IllegalArgumentException exception) {
            if (exception instanceof IllegalArgumentException && onInvalidArgument != null) {
                onInvalidArgument.accept((IllegalArgumentException) exception);
            }
            return null;
        } finally {
            inflater.end();
        }
    }
    
    private static JsonNode tryParseXml(byte[] xml, Consumer<IllegalArgumentException> onInvalidArgument) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");

            Element root = factory.newDocumentBuilder()
                    .parse(new ByteArrayInputStream(xml))
                    .getDocumentElement();

            Map<String, Object> document = new LinkedHashMap<String, Object>();
            document.put(root.getNodeName(), xmlElementToValue(root));
            return new ObjectMapper().valueToTree(document);
        } catch (Exception exception) {
            if (exception instanceof IllegalArgumentException && onInvalidArgument != null) {
                onInvalidArgument.accept((IllegalArgumentException) exception);
            }
            return null;
        }
    }
    
    @SuppressWarnings("unchecked")
    private static void appendXmlChild(Map<String, Object> parent, Element child) {
        String name = child.getNodeName();
        Object childValue = xmlElementToValue(child);
        Object existing = parent.get(name);
        if (existing == null) {
            parent.put(name, childValue);
        } else if (existing instanceof List) {
            ((List<Object>) existing).add(childValue);
        } else {
            List<Object> values = new ArrayList<Object>();
            values.add(existing);
            values.add(childValue);
            parent.put(name, values);
        }
    }

    private static Object xmlElementToValue(Element element) {
        Map<String, Object> value = new LinkedHashMap<String, Object>();
        NamedNodeMap attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Node attribute = attributes.item(i);
            value.put("@" + attribute.getNodeName(), attribute.getNodeValue());
        }

        StringBuilder text = new StringBuilder();
        NodeList children = element.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                appendXmlChild(value, (Element) child);
            } else if (child.getNodeType() == Node.TEXT_NODE
                    || child.getNodeType() == Node.CDATA_SECTION_NODE) {
                text.append(child.getNodeValue());
            }
        }

        String textValue = text.toString().trim();
        if (value.isEmpty()) {
            return textValue;
        }
        if (!textValue.isEmpty()) {
            value.put("#text", textValue);
        }
        return value;
    }

}
