package net.i2pm.alps.verification;

import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.vocab.Alps;
import net.i2pm.alps.vocab.StandardPass;

import java.util.ArrayList;
import java.util.List;

/** A message exchange. Sender, receiver and message may be null if the model leaves them out. */
record Exchange(PassElement element, Type type, PassElement sender, PassElement receiver, PassElement message) {

    enum Type { STANDARD, ABSTRACT, FINALIZED }

    static List<Exchange> of(PassProcessModel model) {
        List<Exchange> result = new ArrayList<>();
        for (PassElement e : model.elements(PassElement.class)) {
            Type type = legacyType(e);
            if (type == null) {
                if (!(e instanceof MessageExchange)) continue;
                type = e.hasType(Alps.FinalizedMessageExchange) ? Type.FINALIZED
                        : e.hasType(Alps.AbstractMessageExchange) ? Type.ABSTRACT : Type.STANDARD;
            }
            result.add(new Exchange(e, type, first(e, StandardPass.hasSender), first(e, StandardPass.hasReceiver),
                    first(e, StandardPass.hasMessageType)));
        }
        return result;
    }

    /** The type of an exchange as older Visio exports wrote it, with names the ontology does not have; else null. */
    static Type legacyType(PassElement e) {
        for (String t : e.typeIris()) {
            if (t.equals(StandardPass.NS + "AbstractMessageExchange") || t.equals(StandardPass.NS + "AbstractMessageConnector")
                    || t.equals(Alps.NS + "AbstractMessageConnector")) return Type.ABSTRACT;
            if (t.equals(StandardPass.NS + "FinalizedMessageExchange") || t.equals(StandardPass.NS + "FinalizedMessageConnector")
                    || t.equals(Alps.NS + "FinalizedMessageConnector")) return Type.FINALIZED;
        }
        return null;
    }

    private static PassElement first(PassElement e, String property) {
        return e.related(property).stream().findFirst().orElse(null);
    }

    boolean isComplete() {
        return sender != null && receiver != null;
    }

    boolean connects(String oneIri, String otherIri) {
        return isComplete() && (sender.iri().equals(oneIri) && receiver.iri().equals(otherIri)
                || sender.iri().equals(otherIri) && receiver.iri().equals(oneIri));
    }

    String messageName() {
        return message == null ? "a message" : Names.quoted(message);
    }
}
