package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;

import java.util.*;

/** Computer-local stock presets. A train takes a snapshot, never a live reference. */
public record StockLibrary(List<Stock> entries) {
    // The two illustrative inputs from the scheduling tutorial.
    public static final Stock PASSENGER = new Stock("客运", 120, .7, .9);
    private static final Stock FREIGHT = new Stock("货运", 80, .35, .9);

    public StockLibrary {
        entries = List.copyOf(entries);
        var distinct = new HashSet<Stock>();
        for (var stock : entries) {
            stock.validate(stock.name());
            check(distinct.add(stock), "车型参数重复 " + stock.name());
        }
    }

    /** Only seed a missing library. An explicitly empty file stays empty. */
    static StockLibrary initial(Result saved) {
        var options = new LinkedHashSet<Stock>();
        options.add(PASSENGER);
        options.add(FREIGHT);
        if (saved != null) for (var train : saved.job().trains()) options.add(train.stock());
        return new StockLibrary(List.copyOf(options));
    }

    public Stock forNewTrain(List<Request> trains) {
        if (!trains.isEmpty() && entries.contains(trains.getLast().stock()))
            return trains.getLast().stock();
        return entries.isEmpty() ? PASSENGER : entries.getFirst();
    }
}
