package net.i2pm.alps.core;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IriRepairTest {

    @Test
    void validIrisAreNeverChanged() {
        for (String iri : new String[] {
                "http://www.i2pm.net/standard-pass-ont#PASSProcessModel",
                "http://example.org/a%20b#x",
                "http://[::1]:8080/model#S1",
                "urn:uuid:e613f938-4505-417e-a2c1-f5798bb5d303",
                "http://example.org/Prozess/Übersicht#Größe",
                "&pass;Subject"}) {
            assertEquals(iri, IriRepair.encode(iri));
        }
    }

    @Test
    void forbiddenCharactersArePercentEncoded() {
        assertEquals("http://e.org/SID%2018#%5BTest%5D_A", IriRepair.encode("http://e.org/SID 18#[Test]_A"));
        assertEquals("http://e.org/a%7Bb%7D%7Cc%5Ed%60e%22", IriRepair.encode("http://e.org/a{b}|c^d`e\""));
        assertEquals("http://e.org/100%25#x", IriRepair.encode("http://e.org/100%#x"));
        assertEquals("&sid;%5BTest%5D", IriRepair.encode("&sid;[Test]"));
    }

    @Test
    void decodingHonorsBomAndDeclaration() {
        byte[] latin1 = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><a>Größe</a>".getBytes(StandardCharsets.ISO_8859_1);
        assertTrue(IriRepair.decode(latin1).contains("Größe"));
        byte[] bom = "﻿<a/>".getBytes(StandardCharsets.UTF_8);
        assertEquals("<a/>", IriRepair.decode(bom));
    }

    @Test
    void onlyRdfAttributesAreRepaired() {
        String xml = "<rdf:RDF xmlns:r=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">"
                + "<x r:about=\"http://e.org/a b\" other:about=\"literal value\"/></rdf:RDF>";
        IriRepair.Result result = IriRepair.scanRdfXml(xml, true);
        assertTrue(result.text().contains("r:about=\"http://e.org/a%20b\""), result.text());
        assertTrue(result.text().contains("other:about=\"literal value\""), result.text());
        assertEquals(1, result.issues().size());
    }
}
