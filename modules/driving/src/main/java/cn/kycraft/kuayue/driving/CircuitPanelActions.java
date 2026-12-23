package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem;

import java.util.UUID;

/**
 * Server-side panel actions. UUID targeting keeps a changing roster from toggling the wrong device.
 */
final class CircuitPanelActions {
    private CircuitPanelActions() {}

    static void apply(
            TrainCircuitSystem circuit,
            TrainSecuritySystem security,
            cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation location,
            UUID here,
            String action,
            int value) {
        if (action.equals("tcs_mode")) {
            if (value == 0 || value == 1)
                circuit.setTractionMode(
                        location,
                        value == 1
                                ? TrainCircuitSystem.TractionMode.LATTICE
                                : TrainCircuitSystem.TractionMode.NATIVE);
        } else if (action.equals("tcs_master")) {
            if (here == null) return;
            if (value == 1 && circuit.devices(location).stream().anyMatch(d -> d.id().equals(here)))
                circuit.selectCab(location, here);
            else if (value == 0
                    && circuit.devices(location).stream()
                            .anyMatch(d -> d.id().equals(here) && d.selected()))
                circuit.releaseCab(location);
        } else if (action.equals("tcs_reset")) circuit.resetEmergency(location);
        else if (action.startsWith("tcs_bypass:") || action.startsWith("tcs_source:")) {
            if (value != 0 && value != 1) return;
            UUID id;
            try {
                id = UUID.fromString(action.substring(action.indexOf(':') + 1));
            } catch (IllegalArgumentException invalid) {
                return;
            }
            if (action.startsWith("tcs_source:")) {
                if (security.providers(location).stream().anyMatch(d -> d.id().equals(id)))
                    security.selectProvider(location, id);
            } else if (circuit.devices(location).stream().anyMatch(d -> d.id().equals(id)))
                circuit.setBypassed(location, id, value == 1);
            else if (security.providers(location).stream().anyMatch(d -> d.id().equals(id)))
                security.setBypassed(location, id, value == 1);
        }
    }
}
