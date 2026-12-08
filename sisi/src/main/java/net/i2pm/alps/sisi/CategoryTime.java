package net.i2pm.alps.sisi;

/**
 * The simulated time spent in states of one element category (the ALPS element categories a modeler defines),
 * in total and by kind of state.
 *
 * @param name          the category's label
 * @param total         all states of the category
 * @param doStates      do states of the category
 * @param sendStates    send states of the category
 * @param receiveStates receive states of the category
 */
public record CategoryTime(String name, TimeStats total, TimeStats doStates, TimeStats sendStates,
                           TimeStats receiveStates) { }
