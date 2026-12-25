package tech.kayys.wayang.publish;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * Checks that the generated POM declares exactly the direct Wayang artifacts
 * declared as direct dependencies by the verified release artifact lock.
 *
 * <p>This is deliberately a direct-root consistency check, not an effective
 * Maven dependency resolver. Transitive external dependencies, BOM mediation,
 * exclusions and repository metadata remain Maven's responsibility.</p>
 */
final class ReleaseArtifactPomVerifier {
    private static final String WAYANG_GROUP = ReleaseArtifactCatalog.GROUP_ID;
    private static final String WAYANG_VERSION = "${wayang.version}";

    private ReleaseArtifactPomVerifier() {
    }

    static void verify(String pomXml, ReleaseArtifactResolver.VerifiedLock lock) {
        if (pomXml == null || pomXml.isBlank()) {
            throw new IllegalArgumentException("Generated release POM is empty");
        }
        if (lock == null) {
            throw new IllegalArgumentException("Verified artifact lock is required");
        }

        Set<String> expected = new TreeSet<>(lock.pomRoots());
        Set<String> actual = new TreeSet<>();
        List<String> errors = new ArrayList<>();
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            var document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(pomXml)));
            Element project = document.getDocumentElement();
            Element dependencies = child(project, "dependencies");
            if (dependencies == null) {
                throw new IllegalArgumentException("Generated release POM has no direct dependencies section");
            }
            for (Element dependency : children(dependencies, "dependency")) {
                String group = value(dependency, "groupId");
                if (!WAYANG_GROUP.equals(group)) {
                    continue;
                }
                String artifact = value(dependency, "artifactId");
                String version = value(dependency, "version");
                if (artifact.isBlank()) {
                    errors.add("Wayang dependency has no artifactId");
                    continue;
                }
                if (!actual.add(artifact)) {
                    errors.add("Duplicate direct Wayang dependency: " + artifact);
                }
                if (!WAYANG_VERSION.equals(version)) {
                    errors.add("Wayang dependency " + artifact + " must use " + WAYANG_VERSION
                            + " but declares " + (version.isBlank() ? "<missing>" : version));
                }
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Cannot parse generated release POM: " + e.getMessage(), e);
        }

        Set<String> missing = new TreeSet<>(expected);
        missing.removeAll(actual);
        Set<String> extra = new TreeSet<>(actual);
        extra.removeAll(expected);
        if (!missing.isEmpty()) errors.add("POM is missing locked Wayang root(s): " + missing);
        if (!extra.isEmpty()) errors.add("POM declares unselected Wayang root(s): " + extra);
        if (!errors.isEmpty()) {
            errors.sort(String::compareTo);
            throw new IllegalArgumentException("Generated POM does not match artifact lock: "
                    + String.join("; ", errors));
        }
    }

    private static Element child(Element parent, String name) {
        for (Element element : children(parent, name)) return element;
        return null;
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node instanceof Element element && name.equals(localName(element))) {
                result.add(element);
            }
        }
        return result;
    }

    private static String value(Element parent, String name) {
        Element element = child(parent, name);
        return element == null ? "" : element.getTextContent().strip();
    }

    private static String localName(Element element) {
        return element.getLocalName() == null ? element.getTagName() : element.getLocalName();
    }
}
