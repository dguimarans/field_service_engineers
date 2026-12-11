package run;

import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;

import problem.Instance;
import problem.Task;
import simulation.CallbackTime;
import simulation.Dispatcher;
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
		out.println("| Scenario | Approach | FSEs | Routes | Travel | Waiting | Cost | M1 same FSE+day / reassigned / moved day (%) | M2 known at start of day (%) | M3 in-day changes per route-day (avg / max) | Response prio 3 avg/max (min) | Response prio 2 avg/max (min) | Late callbacks | Unserved jobs | Violations |");
		out.println("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|");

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

			Dispatcher strict = new Dispatcher(instance);
			Solution ds = strict.solveMinFleet(60);
			Dispatcher same = new Dispatcher(instance);
			Solution ss = same.run(fses);
			Dispatcher lateOk = null;
			Solution ls = null;
			if(strict.getLateCallbacks() > 0) {
				lateOk = new Dispatcher(instance);
				ls = lateOk.solveMinFleet(60, true);
			}
			System.setOut(out);

			out.println("| " + n + " | planned | " + fses + " | " + plan.getNumberRoutes() + " | " + plan.getTimeCost() + " | " + plan.getWaitingCost()
					+ " | " + plan.getTotalCost() + String.format(" | %.1f / %.1f / %.1f | %.1f | %.3f / %d | %s | %s | %d | %d | %d |",
					m.getPctSameFseDay(), m.getPctReassigned(), m.getPctMovedDay(), m.getPctKnownAtStartOfDay(),
					m.getInDayChangesAvgPerRouteDay(), m.getInDayChangesMax(), rs.format(3), rs.format(2), lu[0], lu[1], v.size()));
			row(out, instance, n, "dispatcher (min K, no late)", strict, ds);
			row(out, instance, n, "dispatcher (same FSEs)", same, ss);
			if(lateOk != null) row(out, instance, n, "dispatcher (min K, late allowed)", lateOk, ls);
		}

		out.println();
		out.println("Legend:");
		out.println("- FSEs: engineers used (planned: resources with >= 1 route; dispatcher: fleet size K).");
		out.println("- Routes: non-empty (FSE, day) routes. Travel / Waiting: total minutes; waiting = gaps between jobs, not before the first job. Cost = Travel + Waiting.");
		out.println("- M1: % of planned (non-callback) jobs executed by the same FSE on the same day as in the initial plan / by another FSE the same day / on another day (n/a for the plan-free dispatcher).");
		out.println("- M2: % of executed jobs that were in that FSE's plan for that day at the start of the day (dispatcher: only the first job of each route-day).");
		out.println("- M3: callback events that changed an FSE's route on its own day, per route-day (average / max); dispatcher: every job after the first is a new instruction.");
		out.println("- Response prio 3 / 2: callback start minus call time (deferred callbacks measured from 0 of the next day), average/max minutes ('-' = none).");
		out.println("- Late callbacks: callbacks only, served after their static effective day (CallbackTime: shift-end deferral, pairs at the earlier call time with the longer duration). The planned approach's dynamic deferrals (no FSE can serve the callback that day) therefore count as late too.");
		out.println("- Unserved jobs: planned jobs (a job split by suspensions counts as served if any piece is routed) and callbacks that are in no route.");
		out.println("- Violations: SolutionChecker violations only (for the dispatcher these include late callbacks and unserved jobs as the checker sees them).");
		out.println("- Dispatcher variants: 'min K, no late' = smallest fleet serving every job and every callback on its day; 'same FSEs' = K equal to the planned FSEs; 'min K, late allowed' = smallest fleet completing all jobs (shown only when it differs).");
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
				+ " | " + ds.getTotalCost() + String.format(" | n/a | %.1f | %.3f / %d | %s | %s | %d | %d | %d |",
				Dispatcher.pctKnownAtStartOfDay(ds), rd == 0 ? 0.0 : (double) dis[0] / rd, dis[1], drs.format(3), drs.format(2),
				lu[0], lu[1], dispatcher.getViolations().size()));
	}

	private static int fses(Solution s) {
		int[][] m = s.getResourceDayRoute();
		int c = 0;
		for(int[] row : m) for(int x : row) if(x >= 0) { c++; break; }
		return c;
	}
}
