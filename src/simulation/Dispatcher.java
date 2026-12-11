package simulation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Hashtable;

import problem.Instance;
import problem.Task;
import solver.Route;
import solver.Solution;
import solver.SolutionChecker;

/**
 * Myopic, plan-free dispatcher baseline. K FSEs work every day (resources 0..K-1, shift 0..shiftDuration).
 * Nobody sees the plan: whenever an FSE becomes free at time T at location L it is sent to
 *   (1) the released, unserved callback with the highest priority (then nearest to L) that fits in the shift;
 *   (2) else the nearest pending planned job (ties: longer duration first, then lower ID) that fits in the shift;
 *   (3) else, if callbacks will still arrive that day, it waits for the next arrival and retries;
 *   (4) else its day ends.
 * No preemption. Log-in (no position yet, first job of the day): callbacks by (priority desc, call time, ID), else the
 * shortest pending planned job (ties: lower ID; the longest-first alternative sends every FSE into a ~7 h job and starves callbacks); FSEs pick in index order, so they pick distinct jobs. An FSE logs in at
 * the location of its first job at the job's start (no travel / no waiting counted before the first job).
 * Collaborative pairs: the FSE picking one job also takes the partner to the other active FSE that can arrive earliest;
 * both start at the latest arrival (and not before the release of either job) and end together (the shorter job starts
 * later). If no FSE can do the pair within the shift, the job is skipped for now.
 * Callbacks not served on their (possibly deferred) day are carried to the next day and counted as late.
 */
public class Dispatcher {

	private static class FSE {
		int free;
		int loc;
		boolean active;
		ArrayList<Integer> tasks = new ArrayList<Integer>();
		ArrayList<Integer> starts = new ArrayList<Integer>();
		ArrayList<Integer> ends = new ArrayList<Integer>();
	}

	private final Instance instance;
	private final int shift;
	private final int days;

	// Result of the last run(K)
	private int fses;
	private Solution solution;
	private int lateCallbacks;
	private int unservedPlanned;
	private int unservedCallbacks;
	private ArrayList<String> violations = new ArrayList<String>();

	public Dispatcher(Instance instance) {
		this.instance = instance;
		this.shift = instance.getShiftDuration();
		this.days = instance.getResources().get(0).getStartShift().length;
	}

	public int getFses() { return fses; }
	public Solution getSolution() { return solution; }
	public int getLateCallbacks() { return lateCallbacks; }
	public int getUnservedPlanned() { return unservedPlanned; }
	public int getUnservedCallbacks() { return unservedCallbacks; }
	public ArrayList<String> getViolations() { return violations; }
	public boolean isFeasible() { return unservedPlanned == 0 && unservedCallbacks == 0 && lateCallbacks == 0 && violations.isEmpty(); }

	// Smallest K (from 1) for which everything is done within the horizon and no callback is late; if no K up to
	// maxK works, the smallest K for which everything is done is returned (late callbacks are reported).
	public Solution solveMinFleet(int maxK) {
		return solveMinFleet(maxK, false);
	}

	// With allowLate = true the smallest K that completes every job within the horizon is returned (late callbacks allowed).
	public Solution solveMinFleet(int maxK, boolean allowLate) {
		int firstComplete = -1;
		for(int k = 1; k <= maxK; k++) {
			run(k);
			if(unservedPlanned == 0 && unservedCallbacks == 0) {
				if(firstComplete < 0) firstComplete = k;
				if(allowLate || lateCallbacks == 0) return solution;
			}
		}
		if(firstComplete > 0) run(firstComplete);
		return solution;
	}

	private Task job(int id) {
		Task t = instance.getTasks().get(id);
		return t != null ? t : instance.getCallbacks().get(id);
	}

	private int travel(int from, int to) {
		return instance.getTravTime(from, to);
	}

	public Solution run(int k) {
		this.fses = k;
		this.lateCallbacks = 0;

		// Effective call time of every callback (same deferral rule as Simulation)
		HashMap<Integer, Integer> effDay = new HashMap<Integer, Integer>(), effT = new HashMap<Integer, Integer>();
		for(Task cb : instance.getCallbacks().values()) {
			int eff = CallbackTime.effectiveCallTime(instance, cb);
			effDay.put(cb.getTaskID(), eff / 1440);
			effT.put(cb.getTaskID(), eff % 1440);
		}

		HashSet<Integer> done = new HashSet<Integer>();
		ArrayList<Integer> pendingPlanned = new ArrayList<Integer>(instance.getTasks().keySet());
		Collections.sort(pendingPlanned);
		ArrayList<Integer> pendingCb = new ArrayList<Integer>(instance.getCallbacks().keySet());
		Collections.sort(pendingCb);

		ArrayList<Route> routes = new ArrayList<Route>();
		int[][] matrix = new int[k][days];
		for(int[] row : matrix) java.util.Arrays.fill(row, -1);
		Hashtable<Integer, ArrayList<Integer>> routesByDay = new Hashtable<Integer, ArrayList<Integer>>();
		for(int d = 0; d < days; d++) routesByDay.put(d, new ArrayList<Integer>());

		FSE[] f = new FSE[k];
		for(int d = 0; d < days; d++) {
			for(int i = 0; i < k; i++) {
				f[i] = new FSE();
				f[i].free = 0; f[i].loc = -1; f[i].active = true;
			}
			while(true) {
				int cur = -1;
				for(int i = 0; i < k; i++)
					if(f[i].active && (cur < 0 || f[i].free < f[cur].free)) cur = i;
				if(cur < 0) break;
				FSE me = f[cur];
				int T = me.free;

				// candidate lists
				ArrayList<Integer> cbs = new ArrayList<Integer>();
				for(int id : pendingCb)
					if(!done.contains(id) && (effDay.get(id) < d || (effDay.get(id) == d && effT.get(id) <= T))) cbs.add(id);
				final int loc = me.loc;
				Collections.sort(cbs, new Comparator<Integer>() {
					public int compare(Integer a, Integer b) {
						Task x = job(a), y = job(b);
						if(x.getPriority() != y.getPriority()) return Integer.compare(y.getPriority(), x.getPriority());
						if(loc >= 0) {
							int ta = travel(loc, x.getLocation()), tb = travel(loc, y.getLocation());
							if(ta != tb) return Integer.compare(ta, tb);
						} else if(x.getTimeEvent() != y.getTimeEvent()) return Integer.compare(x.getTimeEvent(), y.getTimeEvent());
						return Integer.compare(a, b);
					}
				});
				ArrayList<Integer> pl = new ArrayList<Integer>();
				for(int id : pendingPlanned) if(!done.contains(id)) pl.add(id);
				Collections.sort(pl, new Comparator<Integer>() {
					public int compare(Integer a, Integer b) {
						Task x = job(a), y = job(b);
						if(loc >= 0) {
							int ta = travel(loc, x.getLocation()), tb = travel(loc, y.getLocation());
							if(ta != tb) return Integer.compare(ta, tb);
						}
						if(x.getDuration() != y.getDuration())
							return loc >= 0 ? Integer.compare(y.getDuration(), x.getDuration()) : Integer.compare(x.getDuration(), y.getDuration());
						return Integer.compare(a, b);
					}
				});

				boolean assigned = false;
				for(int pass = 0; pass < 2 && !assigned; pass++) {
					for(int id : (pass == 0 ? cbs : pl)) {
						if(tryAssign(f, cur, id, d, done, effDay, effT)) { assigned = true; break; }
					}
				}
				if(assigned) continue;

				// (3) wait for the next arrival of a callback of today, (4) else the day ends
				int next = Integer.MAX_VALUE;
				for(int id : pendingCb)
					if(!done.contains(id) && effDay.get(id) == d && effT.get(id) > T) next = Math.min(next, effT.get(id));
				if(next != Integer.MAX_VALUE) me.free = next;
				else me.active = false;
			}

			// close the day: one route per FSE with >= 1 job
			for(int i = 0; i < k; i++) {
				if(f[i].tasks.isEmpty()) continue;
				Route route = new Route(shift);
				route.setStartOffset(f[i].starts.get(0)); // log-in at the first job's start
				route.setRouteTasks(f[i].tasks);
				route.setStartTimes(f[i].starts);
				route.setEndTimes(f[i].ends);
				int trav = 0, dist = 0, work = 0, wait = 0;
				for(int p = 0; p < f[i].tasks.size(); p++) {
					Task t = job(f[i].tasks.get(p));
					work += t.getDuration();
					if(p > 0) {
						Task prev = job(f[i].tasks.get(p - 1));
						int tt = travel(prev.getLocation(), t.getLocation());
						trav += tt;
						dist += instance.getDistance(prev.getLocation(), t.getLocation());
						wait += f[i].starts.get(p) - f[i].ends.get(p - 1) - tt;
					}
					if(effDay.containsKey(t.getTaskID()) && effDay.get(t.getTaskID()) < d) lateCallbacks++;
				}
				route.setTravelTime(trav);
				route.setTotalDistance(dist);
				route.setWorkingTime(work);
				route.setWaitingTime(wait);
				route.setTotalTime(trav + work + wait);
				matrix[i][d] = routes.size();
				routesByDay.get(d).add(routes.size());
				routes.add(route);
			}
		}

		unservedPlanned = 0;
		for(int id : pendingPlanned) if(!done.contains(id)) unservedPlanned++;
		unservedCallbacks = 0;
		for(int id : pendingCb) if(!done.contains(id)) unservedCallbacks++;

		solution = new Solution();
		solution.setRoutes(routes);
		solution.setResourceDayRoute(matrix);
		solution.setRoutesByDay(routesByDay);

		violations = new ArrayList<String>(new SolutionChecker(instance).check(solution));
		return solution;
	}

	// Tries to assign job id (and its partner, if any) when FSE f[cur] is free. Returns false if not possible.
	private boolean tryAssign(FSE[] f, int cur, int id, int d, HashSet<Integer> done,
			HashMap<Integer, Integer> effDay, HashMap<Integer, Integer> effT) {
		FSE me = f[cur];
		Task a = job(id);
		int T = me.free;
		int arrMe = me.loc < 0 ? T : T + travel(me.loc, a.getLocation());
		int relA = release(id, d, effDay, effT);
		if(relA > Math.max(T, arrMe)) return false; // only released jobs are considered
		int start = arrMe;

		if(!instance.isCollaboration(id)) {
			if(start + a.getDuration() > shift) return false;
			commit(me, id, start, start + a.getDuration());
			done.add(id);
			return true;
		}

		int pid = instance.getCollabPair(id);
		if(done.contains(pid)) return false;
		Task p = job(pid);
		if(p == null) return false;
		int relP = release(pid, d, effDay, effT);
		if(relP == Integer.MAX_VALUE) return false;
		int best = -1, bestArr = Integer.MAX_VALUE;
		for(int g = 0; g < f.length; g++) {
			if(g == cur || !f[g].active) continue;
			int arr = f[g].loc < 0 ? f[g].free : f[g].free + travel(f[g].loc, p.getLocation());
			if(arr < bestArr) { bestArr = arr; best = g; }
		}
		if(best < 0) return false;
		int s = Math.max(Math.max(arrMe, bestArr), Math.max(relA, relP));
		int e = s + Math.max(a.getDuration(), p.getDuration());
		if(e > shift) return false;
		commit(me, id, e - a.getDuration(), e);
		commit(f[best], pid, e - p.getDuration(), e);
		done.add(id);
		done.add(pid);
		return true;
	}

	// Local release time of a job on day d (0 for planned jobs and carried callbacks; MAX if not yet called).
	private int release(int id, int d, HashMap<Integer, Integer> effDay, HashMap<Integer, Integer> effT) {
		Integer day = effDay.get(id);
		if(day == null || day < d) return 0;
		if(day > d) return Integer.MAX_VALUE;
		return effT.get(id);
	}

	private void commit(FSE e, int id, int start, int end) {
		e.tasks.add(id);
		e.starts.add(start);
		e.ends.add(end);
		e.free = end;
		e.loc = job(id).getLocation();
	}

	// ---------------------------------------------------------------- metrics by construction

	public static int jobs(Solution s) {
		int n = 0;
		for(Route r : s.getRoutes()) n += r.getRouteTasks().size();
		return n;
	}

	// % of jobs known at the start of the day: only the first job of every route-day is known at log-in.
	public static double pctKnownAtStartOfDay(Solution s) {
		int n = jobs(s), rd = 0;
		for(Route r : s.getRoutes()) if(!r.getRouteTasks().isEmpty()) rd++;
		return n == 0 ? 0 : 100.0 * rd / n;
	}

	// In-day disruptions: every job after the first of a route-day is a new instruction. {total, max}
	public static int[] inDayDisruptions(Solution s) {
		int total = 0, max = 0;
		for(Route r : s.getRoutes()) {
			if(r.getRouteTasks().isEmpty()) continue;
			total += r.getRouteTasks().size() - 1;
			max = Math.max(max, r.getRouteTasks().size() - 1);
		}
		return new int[] { total, max };
	}

	public void print() {
		Solution s = solution;
		int rd = s.getNumberRoutes();
		int[] dis = inDayDisruptions(s);
		System.out.println("=== Dispatcher baseline ===");
		System.out.println("FSEs (minimal K):\t" + fses);
		System.out.println("Routes:\t\t" + s.getNumberRoutes());
		System.out.println("Working Time:\t" + s.getWorkingTime());
		System.out.println("Travel Time:\t" + s.getTimeCost());
		System.out.println("Waiting Time:\t" + s.getWaitingCost());
		System.out.println("Total Cost:\t" + s.getTotalCost());
		System.out.println("Distance:\t" + s.getDistanceCost());
		System.out.println("Unserved planned/callbacks: " + unservedPlanned + "/" + unservedCallbacks + ", late callbacks: " + lateCallbacks);
		System.out.println("Violations: " + violations.size());
		for(int i = 0; i < Math.min(20, violations.size()); i++) System.out.println("  " + violations.get(i));
		System.out.println("M2 known at start of day: " + String.format("%.1f%%", pctKnownAtStartOfDay(s)));
		System.out.println("M3 in-day disruptions: total " + dis[0] + ", avg per route-day " + String.format("%.3f", rd == 0 ? 0 : (double) dis[0] / rd) + ", max " + dis[1]);
		DisruptionMetrics.printResponse(DisruptionMetrics.responseTimes(instance, s));
	}
}
