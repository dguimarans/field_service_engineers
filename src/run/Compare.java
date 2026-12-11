package run;

import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;

import problem.Instance;
import problem.Task;
import simulation.CallbackTime;
import simulation.Dispatcher;
import simulation.Dispatcher.Policy;
import simulation.DisruptionMetrics;
import simulation.DisruptionMetrics.ResponseStats;
import simulation.Simulation;
import solver.Insertion;
import solver.Route;
import solver.Solution;
import solver.SolutionChecker;

/** Planned approach vs. myopic dispatcher baseline. Usage: java -cp bin run.Compare [scenario numbers...] (cwd = project root). */
public class Compare {

	public static void main(String[] args) {
		int[] scenarios = { 3, 4, 7, 8, 1, 2, 5, 6 };
		if(args.length > 0) {
			scenarios = new int[args.length];
			for(int i = 0; i < args.length; i++) scenarios[i] = Integer.parseInt(args[i]);
		}

		PrintStream out = System.out;
		PrintStream quiet = new PrintStream(new OutputStream() { public void write(int b) { } });
		out.println("| Scenario | Approach | FSEs | Routes | Travel | Waiting | Cost | M1 same FSE+day / reassigned / moved day (%) | M2 known at start of day (%) | M3 in-day changes per route-day (avg / max) | Response prio 3 avg/max (min) | Response prio 2 avg/max (min) | Late callbacks | Unserved jobs | Overtime (min) | Violations |");
		out.println("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|");

		for(int n : scenarios) {
			System.setOut(quiet);
			Instance instance = new Instance("instances/scenario" + n + ".txt");
			Solution plan = new Insertion(instance).solveByDistance();
			Simulation sim = new Simulation(instance, plan);
			sim.run();
			ArrayList<String> v = new SolutionChecker(instance).check(plan);
			DisruptionMetrics m = sim.getMetrics();
			ResponseStats rs = DisruptionMetrics.responseTimes(instance, plan);
			int fses = fses(plan);
			int[] lu = lateAndUnserved(instance, plan);

			Dispatcher[] strict = new Dispatcher[Policy.values().length], same = new Dispatcher[strict.length];
			Solution[] ds = new Solution[strict.length], ss = new Solution[strict.length];
			for(Policy p : Policy.values()) {
				int i = p.ordinal();
				strict[i] = new Dispatcher(instance, p);
				ds[i] = strict[i].solveMinFleet(60);
				same[i] = new Dispatcher(instance, p);
				ss[i] = same[i].run(fses);
			}
			System.setOut(out);

			out.println("| " + n + " | planned | " + fses + " | " + plan.getNumberRoutes() + " | " + plan.getTimeCost() + " | " + plan.getWaitingCost()
					+ " | " + plan.getTotalCost() + String.format(" | %.1f / %.1f / %.1f | %.1f | %.3f / %d | %s | %s | %d | %d | %d | %d |",
					m.getPctSameFseDay(), m.getPctReassigned(), m.getPctMovedDay(), m.getPctKnownAtStartOfDay(),
					m.getInDayChangesAvgPerRouteDay(), m.getInDayChangesMax(), rs.format(3), rs.format(2), lu[0], lu[1],
					Dispatcher.overtime(plan, instance.getShiftDuration()), v.size()));
			for(Policy p : Policy.values()) {
				int i = p.ordinal();
				row(out, instance, n, p.name().toLowerCase() + " (min K)", strict[i], ds[i]);
				row(out, instance, n, p.name().toLowerCase() + " (plan K)", same[i], ss[i]);
			}
		}

		out.println();
		out.println("Legend:");
		out.println("- FSEs: engineers used (planned: resources with >= 1 route; dispatcher: fleet size K).");
		out.println("- Routes: non-empty (FSE, day) routes. Travel / Waiting: total minutes; waiting = gaps between jobs, not before the first job. Cost = Travel + Waiting.");
		out.println("- M1: % of planned (non-callback) jobs executed by the same FSE on the same day as in the initial plan / by another FSE the same day / on another day (n/a for the plan-free dispatcher).");
		out.println("- M2: % of executed jobs that were in that FSE's plan for that day at the start of the day (dispatcher: only the first job of each route-day).");
		out.println("- M3: callback events that changed an FSE's route on its own day, per route-day (average / max); dispatcher: every job after the first is a new instruction.");
		out.println("- Response prio 3 / 2: callback start minus call time (deferred callbacks measured from 0 of the next day), average/max minutes ('-' = none). High-priority callbacks are never deferred, so their response is measured from the call time.");
		out.println("- Late callbacks: callbacks served after their effective day (CallbackTime: shift-end deferral, pairs at the earlier call time with the longer duration). High-priority (3) callbacks are never deferred by the dispatchers, so for them only medium callbacks can be late. The planned approach's dynamic deferrals also count as late.");
		out.println("- Unserved jobs: planned jobs (a job split by suspensions counts as served if any piece is routed) and callbacks that are in no route.");
		out.println("- Overtime (min): minutes worked after the end of the shift, summed over routes (last job end - shift). Dispatchers allow it only for a high-priority callback (or pair) that nobody can finish within the shift on its day: served by the FSE minimising response + overtime, who then stops for the day.");
		out.println("- Violations: SolutionChecker violations only (for the dispatchers these include late callbacks, unserved jobs; overtime after a high-priority callback is allowed).");
		out.println("- Dispatcher rows: shortest / longest / closest = policy choosing the next planned job (shortest or longest duration among those that fit, ties nearest; closest = nearest to the current location, ties shortest; log-in: shortest). Callbacks first (priority, then nearest) in all policies. '(min K)' = smallest fleet serving every job with no late callback; '(plan K)' = same number of FSEs as the planned approach.");
	}

	// {late callbacks, unserved jobs}: late = callbacks served after their static effective day (CallbackTime); unserved =
	// planned jobs (any piece of the original) and callbacks that are in no route.
	private static int[] lateAndUnserved(Instance instance, Solution s) {
		int[] dayOfRoute = new int[s.getRoutes().size()];
		Arrays.fill(dayOfRoute, -1);
		for(int[] row : s.getResourceDayRoute())
			for(int j = 0; j < row.length; j++) if(row[j] >= 0 && row[j] < dayOfRoute.length) dayOfRoute[row[j]] = j;
		java.util.HashMap<Integer, Integer> served = new java.util.HashMap<Integer, Integer>();
		for(int r = 0; r < dayOfRoute.length; r++)
			if(dayOfRoute[r] >= 0) for(int id : s.getRoutes().get(r).getRouteTasks()) served.put(instance.getOriginalTaskId(id), dayOfRoute[r]);
		int late = 0, unserved = 0;
		for(Integer id : instance.getTasks().keySet()) if(!served.containsKey(id)) unserved++;
		for(Task cb : instance.getCallbacks().values()) {
			Integer d = served.get(cb.getTaskID());
			if(d == null) unserved++;
			else if(d > CallbackTime.effectiveCallTime(instance, cb) / 1440) late++;
		}
		return new int[] { late, unserved };
	}

	private static void row(PrintStream out, Instance instance, int n, String name, Dispatcher dispatcher, Solution ds) {
		int rd = ds.getNumberRoutes();
		int[] dis = Dispatcher.inDayDisruptions(ds);
		ResponseStats drs = DisruptionMetrics.responseTimes(instance, ds);
		int[] lu = lateAndUnserved(instance, ds);
		out.println("| " + n + " | " + name + " | " + dispatcher.getFses() + " | " + rd + " | " + ds.getTimeCost() + " | " + ds.getWaitingCost()
				+ " | " + ds.getTotalCost() + String.format(" | n/a | %.1f | %.3f / %d | %s | %s | %d | %d | %d | %d |",
				Dispatcher.pctKnownAtStartOfDay(ds), rd == 0 ? 0.0 : (double) dis[0] / rd, dis[1], drs.format(3), drs.format(2),
				lu[0], lu[1], Dispatcher.overtime(ds, instance.getShiftDuration()), dispatcher.getViolations().size()));
	}

	private static int fses(Solution s) {
		int[][] m = s.getResourceDayRoute();
		int c = 0;
		for(int[] row : m) for(int x : row) if(x >= 0) { c++; break; }
		return c;
	}
}
