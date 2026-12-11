package simulation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;

import problem.Instance;
import problem.Task;
import solver.Route;
import solver.Solution;

/**
 * Disruption metrics of the planned approach, computed by snapshotting the (resource, day) -> job-ID lists
 * of a Solution before/after every callback event (see Simulation.run()).
 *
 * M1 plan stability vs. the initial plan, M2 start-of-day visibility, M3 in-day disruptions.
 * It also offers static helpers (response times, metrics of a plan-free dispatcher) that work on any Solution.
 */
public class DisruptionMetrics {

	private static final int[] EMPTY = new int[0];

	private final Instance instance;
	private final Solution solution;
	private int days;

	private int[][][] initial;
	private int[][][] before;
	private int[][][][] startOfDay;
	private int[][][] last;          // final snapshot
	private int lastRecorded = -1;   // last day for which the start-of-day plan was recorded

	private int events = 0;
	private int totalEntriesChanged = 0;      // route-days changed, summed over all events (any day)
	private final HashMap<Integer, Integer> inDayChanges = new HashMap<Integer, Integer>(); // key res*100000+day

	public DisruptionMetrics(Instance instance, Solution solution) {
		this.instance = instance;
		this.solution = solution;
		this.days = solution.getResourceDayRoute()[0].length;
		this.startOfDay = new int[days][][][];
		this.initial = snapshot(solution);
	}

	// ---------------------------------------------------------------- hooks used by Simulation

	// Call right before a callback is processed (effective day after deferral).
	public void beforeCallback(int day) {
		before = snapshot(solution);
		recordStartOfDay(day, before);
	}

	// Call right after a callback (and its displaced tasks) has been processed.
	public void afterCallback(int day) {
		int[][][] after = snapshot(solution);
		events++;
		int rows = Math.max(rowsOf(before), rowsOf(after));
		for(int r = 0; r < rows; r++) {
			for(int d = 0; d < days; d++) {
				if(!Arrays.equals(get(before, r, d), get(after, r, d))) {
					totalEntriesChanged++;
					if(d == day) inDayChanges.merge(r * 100000 + d, 1, Integer::sum);
				}
			}
		}
	}

	// Call after the last callback: closes the start-of-day plans of the remaining days.
	public void finish() {
		last = snapshot(solution);
		recordStartOfDay(days - 1, last);
	}

	private void recordStartOfDay(int day, int[][][] snap) {
		for(int d = lastRecorded + 1; d <= Math.min(day, days - 1); d++) startOfDay[d] = snap;
		lastRecorded = Math.max(lastRecorded, Math.min(day, days - 1));
	}

	// ---------------------------------------------------------------- snapshots

	private static int rowsOf(int[][][] s) {
		return s == null ? 0 : s.length;
	}

	private static int[] get(int[][][] s, int r, int d) {
		if(s == null || r >= s.length || d >= s[r].length) return EMPTY;
		return s[r][d];
	}

	// snapshot[resource][day] = job IDs of the route assigned to (resource, day), empty if none.
	public static int[][][] snapshot(Solution solution) {
		int[][] matrix = solution.getResourceDayRoute();
		int[][][] snap = new int[matrix.length][matrix[0].length][];
		for(int i = 0; i < matrix.length; i++) {
			for(int j = 0; j < matrix[i].length; j++) {
				int r = matrix[i][j];
				if(r < 0 || r >= solution.getRoutes().size()) { snap[i][j] = EMPTY; continue; }
				ArrayList<Integer> tasks = solution.getRoutes().get(r).getRouteTasks();
				int[] a = new int[tasks.size()];
				for(int k = 0; k < a.length; k++) a[k] = tasks.get(k);
				snap[i][j] = a;
			}
		}
		return snap;
	}

	// ---------------------------------------------------------------- M1

	private int[][][] finalSnap() {
		return last != null ? last : snapshot(solution);
	}

	// Original job ID (a dummy created by a suspension maps to the planned job it was split from).
	private int orig(int id) {
		return instance.getOriginalTaskId(id);
	}

	// Position {resource, day} of every original job. A job split into several pieces is located by its first piece
	// (earliest day, then lowest resource, then earliest in the route).
	private HashMap<Integer, int[]> locate(int[][][] s) {
		HashMap<Integer, int[]> pos = new HashMap<Integer, int[]>();
		int rows = rowsOf(s);
		for(int d = 0; d < days; d++)
			for(int r = 0; r < rows; r++)
				for(int id : get(s, r, d)) if(!pos.containsKey(orig(id))) pos.put(orig(id), new int[] { r, d });
		return pos;
	}

	public int plannedJobs() { return instance.getTasks().size(); }

	private int[] m1Counts() {
		HashMap<Integer, int[]> a = locate(initial), b = locate(finalSnap());
		int same = 0, reassigned = 0, moved = 0, missing = 0;
		for(Integer id : instance.getTasks().keySet()) {
			int[] p = a.get(id), q = b.get(id);
			if(p == null || q == null) { missing++; continue; }
			if(p[1] != q[1]) moved++;
			else if(p[0] != q[0]) reassigned++;
			else same++;
		}
		return new int[] { same, reassigned, moved, missing };
	}

	public int getSameFseDay() { return m1Counts()[0]; }
	public int getReassigned() { return m1Counts()[1]; }
	public int getMovedDay() { return m1Counts()[2]; }
	public double getPctSameFseDay() { return pct(getSameFseDay(), plannedJobs()); }
	public double getPctReassigned() { return pct(getReassigned(), plannedJobs()); }
	public double getPctMovedDay() { return pct(getMovedDay(), plannedJobs()); }

	// Number of route-days (resource, day) whose final sequence differs from the initial plan.
	public int getChangedRouteDays() {
		int[][][] f = finalSnap();
		int rows = Math.max(rowsOf(initial), rowsOf(f)), n = 0;
		for(int r = 0; r < rows; r++)
			for(int d = 0; d < days; d++)
				if(!Arrays.equals(get(initial, r, d), get(f, r, d))) n++;
		return n;
	}

	// ---------------------------------------------------------------- M2

	// Executed jobs are original jobs: all pieces of a suspended job count once, judged by its first piece (earliest day,
	// then lowest resource). A job is known in the morning if its original job was in that FSE's plan for that day.
	private int[] m2Counts(int kind) { // kind 0 = all executed jobs, 1 = planned jobs only, 2 = callbacks only
		int[][][] f = finalSnap();
		int known = 0, total = 0;
		HashSet<Integer> seen = new HashSet<Integer>();
		for(int d = 0; d < days; d++) {
			for(int r = 0; r < f.length; r++) {
				for(int raw : get(f, r, d)) {
					int id = orig(raw);
					if(!seen.add(id)) continue;
					boolean isTask = instance.getTasks().containsKey(id), isCb = instance.getCallbacks().containsKey(id);
					if(kind == 1 && !isTask) continue;
					if(kind == 2 && !isCb) continue;
					total++;
					for(int x : get(startOfDay[d], r, d)) if(orig(x) == id) { known++; break; }
				}
			}
		}
		return new int[] { known, total };
	}

	public double getPctKnownAtStartOfDay() { int[] c = m2Counts(0); return pct(c[0], c[1]); }
	public double getPctKnownPlanned() { int[] c = m2Counts(1); return pct(c[0], c[1]); }
	public double getPctKnownCallbacks() { int[] c = m2Counts(2); return pct(c[0], c[1]); }
	public int getExecutedJobs() { return m2Counts(0)[1]; }

	// ---------------------------------------------------------------- M3

	public int getCallbackEvents() { return events; }

	public int getRouteDays() {
		int n = 0;
		for(int[][] row : finalSnap()) for(int[] e : row) if(e.length > 0) n++;
		return n;
	}

	// Total number of (callback event, route-day) pairs in which the event changed the route of its own day.
	public int getInDayChangesTotal() {
		int s = 0;
		for(int v : inDayChanges.values()) s += v;
		return s;
	}

	public double getInDayChangesAvgPerRouteDay() { return getRouteDays() == 0 ? 0 : (double) getInDayChangesTotal() / getRouteDays(); }

	public int getInDayChangesMax() {
		int m = 0;
		for(int v : inDayChanges.values()) m = Math.max(m, v);
		return m;
	}

	public int getRouteDaysWithChange() { return inDayChanges.size(); }

	// Average number of route-days (any day, incl. future days) changed per callback event.
	public double getAvgRouteDaysChangedPerEvent() { return events == 0 ? 0 : (double) totalEntriesChanged / events; }

	// ---------------------------------------------------------------- response times

	public static class ResponseStats {
		public final int[] count = new int[4];
		public final long[] sum = new long[4];
		public final int[] max = new int[4];

		public void add(int priority, int minutes) {
			int p = Math.max(1, Math.min(3, priority));
			count[p]++; sum[p] += minutes; max[p] = Math.max(max[p], minutes);
		}
		public double avg(int p) { return count[p] == 0 ? 0 : (double) sum[p] / count[p]; }
		public int count() { return count[1] + count[2] + count[3]; }
		public String format(int p) {
			return count[p] == 0 ? "-" : String.format("%.1f/%d", avg(p), max[p]);
		}
	}

	// Response time of every callback found in a route: (day*1440 + start) - (call day*1440 + call time), using the
	// static deferral rule of CallbackTime (dynamic deferrals count as response time). High priority callbacks are
	// never deferred: their response is measured from the call time.
	public static ResponseStats responseTimes(Instance instance, Solution solution) {
		ResponseStats st = new ResponseStats();
		int[][] m = solution.getResourceDayRoute();
		int[] dayOfRoute = new int[solution.getRoutes().size()];
		Arrays.fill(dayOfRoute, -1);
		for(int[] row : m) for(int j = 0; j < row.length; j++) if(row[j] >= 0 && row[j] < dayOfRoute.length) dayOfRoute[row[j]] = j;
		for(int r = 0; r < solution.getRoutes().size(); r++) {
			Route route = solution.getRoutes().get(r);
			if(dayOfRoute[r] < 0) continue;
			for(int i = 0; i < route.getRouteTasks().size(); i++) {
				Task cb = instance.getCallbacks().get(route.getRouteTasks().get(i));
				if(cb == null) continue;
				st.add(cb.getPriority(), dayOfRoute[r] * 1440 + route.getStartTimes().get(i) - CallbackTime.handlingTime(instance, cb));
			}
		}
		return st;
	}

	// ---------------------------------------------------------------- printing

	private static double pct(int a, int b) { return b == 0 ? 0 : 100.0 * a / b; }

	public void print() {
		System.out.println();
		System.out.println("=== Disruption metrics (planned approach) ===");
		int[] c = m1Counts();
		System.out.println("M1 plan stability (" + plannedJobs() + " planned jobs): same FSE and day " + c[0]
				+ String.format(" (%.1f%%)", pct(c[0], plannedJobs())) + ", reassigned to another FSE " + c[1]
				+ String.format(" (%.1f%%)", pct(c[1], plannedJobs())) + ", moved to another day " + c[2]
				+ String.format(" (%.1f%%)", pct(c[2], plannedJobs())) + (c[3] > 0 ? ", missing " + c[3] : ""));
		System.out.println("M1 route-days whose sequence differs from the initial plan: " + getChangedRouteDays());
		int[] k = m2Counts(0), kp = m2Counts(1), kc = m2Counts(2);
		System.out.println("M2 start-of-day visibility: " + String.format("%.1f%%", pct(k[0], k[1])) + " of " + k[1]
				+ " executed jobs known in the morning (planned jobs " + String.format("%.1f%%", pct(kp[0], kp[1]))
				+ ", callbacks " + String.format("%.1f%%", pct(kc[0], kc[1])) + ")");
		System.out.println("M3 in-day disruptions: total " + getInDayChangesTotal() + ", avg per route-day "
				+ String.format("%.3f", getInDayChangesAvgPerRouteDay()) + " (" + getRouteDays() + " route-days), max "
				+ getInDayChangesMax() + ", route-days with >= 1 change " + getRouteDaysWithChange());
		System.out.println("M3 avg route-days changed per callback event (all days): " + String.format("%.3f", getAvgRouteDaysChangedPerEvent())
				+ " (" + events + " events)");
		printResponse(responseTimes(instance, solution));
	}

	public static void printResponse(ResponseStats st) {
		for(int p = 3; p >= 1; p--)
			if(st.count[p] > 0)
				System.out.println("Response time priority " + p + ": count " + st.count[p] + ", avg " + String.format("%.1f", st.avg(p))
						+ " min, max " + st.max[p] + " min");
	}
}
