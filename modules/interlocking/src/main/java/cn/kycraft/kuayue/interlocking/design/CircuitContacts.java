package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;

import java.util.*;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.SELF;

/** Readable contacts in the address space of the graph being edited. */
final class CircuitContacts {
    record Contact(Page address, String name, String title) {}

    private final InterlockingProject project;
    private final String owner;
    private final boolean linked;

    CircuitContacts(InterlockingProject project, String owner, boolean linked) {
        this.project = project;
        this.owner = owner;
        this.linked = linked;
    }

    List<Contact> local() {
        var result = new ArrayList<Contact>();
        append(result, linked ? SELF : owner, owner, "本组 · " + project.name(owner), null);
        return result;
    }

    List<Contact> all() {
        var result = local();
        if (linked) {
            var instance = project.edits.instances.get(owner);
            if (instance == null) return result;
            var template = project.edits.templates.get(instance.template());
            instance.children().forEach((slot, link) -> {
                if (!link.bound()) return;
                var role = template.roles.get(slot);
                var spec = template.interfaces.get(slot);
                String label = role.name() + " · " + project.name(link.target());
                append(result, slot, link.target(), label, spec);
            });
        } else {
            for (var id : project.objects.keySet()) {
                if (!owner.equals(id) && project.combinations.visible(id))
                    append(result, id, id, project.name(id), null);
            }
        }
        return result;
    }

    private void append(List<Contact> result, String slot, String target, String object, CombinationInterface spec) {
        if (!project.objects.containsKey(target)) return;
        // Interface references must survive a rebind to an instance with different member keys.
        var aliases = new HashMap<String, String>();
        if (spec != null) spec.resolve(project, target).forEach((local, real) -> aliases.put(real, local));
        var fields = project.schema(target).members();
        for (var port : project.visiblePorts(owner, target, "")) {
            String key = spec == null ? port : aliases.get(port);
            if (key == null) continue;
            String name = project.portName(target, port);
            String code = fields.get(port).id();
            if (!code.isBlank() && !name.contains(code)) name += " · " + code;
            result.add(new Contact(new Page(slot, key), name, object + " · " + name));
        }
    }
}
