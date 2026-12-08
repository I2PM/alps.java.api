package net.i2pm.alps.sisi;

import java.time.Duration;
import java.util.List;

/**
 * SiSi's value stream (VSM) summary of a process model, as the add-in writes it into the VSM summary shape:
 * message transmission times, by VSM message type, and the subjects' VSM times added up.
 *
 * @param messageTransmission       all messages' transmission times added up (mean, min, max)
 * @param conveyanceInternal        transmission times of messages of VSM type "Conveyance Time (internal)" (mean)
 * @param conveyanceExternal        ... "Conveyance Time (external)"
 * @param informationFlowInternal   ... "Information Flow (internal)"
 * @param informationFlowExternal   ... "Information Flow (external)"
 * @param mainProcessing            the subjects' main processing times added up
 * @param secondaryProcessing       the subjects' secondary processing times added up
 * @param waiting                   the subjects' VSM waiting times added up
 * @param messageCategories         transmission times per message element category
 * @param processCategories         the subjects' times per element category, added up for the whole process
 */
public record ValueStreamSummary(TimeStats messageTransmission, Duration conveyanceInternal,
                                 Duration conveyanceExternal, Duration informationFlowInternal,
                                 Duration informationFlowExternal, TimeStats mainProcessing,
                                 TimeStats secondaryProcessing, TimeStats waiting,
                                 List<MessageCategoryTime> messageCategories, List<CategoryTime> processCategories) {

    public ValueStreamSummary {
        messageCategories = List.copyOf(messageCategories);
        processCategories = List.copyOf(processCategories);
    }

    /**
     * Transmission times of the messages of one element category.
     *
     * @param name     the category's label
     * @param messages how many messages it has
     * @param time     their transmission times added up
     */
    public record MessageCategoryTime(String name, int messages, TimeStats time) { }
}
