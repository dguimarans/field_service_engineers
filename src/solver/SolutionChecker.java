package solver;

import java.util.ArrayList;
import java.util.Hashtable;

import problem.Instance;
import problem.Task;

public class SolutionChecker {

	private Instance instance;
	private ArrayList<String> warnings;

	public SolutionChecker(Instance instance) {
		this.instance = instance;
		this.warnings = new ArrayList<String>();
	}

	public ArrayList<String> getWarnings() {
		return warnings;
	}

	private Task getTask(int id) {
		if(instance.getTasks().containsKey(id)) return instance.getTask(id);
		if(instance.getDummies().containsKey(id)) return instance.getDummy(id);
		return instance.getCallback(id);
	}

	private boolean isHighPriorityCallback(int id) {
		return instance.getCallbacks().containsKey(id) && instance.getCallback(id).getPriority() == 3;
	}

	// Returns the list of violations (empty if the solution is feasible). Collaboration issues are stored as warnings.
	public ArrayList<String> check(Solution solution) {
		ArrayList<String> violations = new ArrayList<String>();
		warnings.clear();
		int shift = instance.getShiftDuration();
		ArrayList<Route> routes = solution.getRoutes();

		// Every task and callback exactly once
		Hashtable<Integer, Integer> count = new Hashtable<Integer, Integer>();
		Hashtable<Integer, Integer> routeOf = new Hashtable<Integer, Integer>();
		for(int r = 0; r < routes.size(); r++) {
			for(Integer task : routes.get(r).getRouteTasks()) {
				count.put(task, count.containsKey(task) ? count.get(task) + 1 : 1);
				routeOf.put(task, r);
			}
		}
		// Planned tasks may be split by suspensions: the pieces (original id and its dummies) must add up to the duration
		Hashtable<Integer, Integer> scheduledDuration = new Hashtable<Integer, Integer>();
		for(Route route : routes) {
			for(int i = 0; i < route.getRouteTasks().size(); i++) {
				int id = route.getRouteTasks().get(i);
				if(!instance.getTasks().containsKey(id) && !instance.getDummies().containsKey(id)) continue;
				int original = instance.getOriginalTaskId(id);
				int piece = route.getEndTimes().get(i) - route.getStartTimes().get(i);
				scheduledDuration.put(original, (scheduledDuration.containsKey(original) ? scheduledDuration.get(original) : 0) + piece);
			}
		}
		for(Integer id : instance.getTasks().keySet()) {
			if(!count.containsKey(id)) violations.add("Task " + id + " is not scheduled");
			int duration = scheduledDuration.containsKey(id) ? scheduledDuration.get(id) : 0;
			if(duration != instance.getTask(id).getDuration())
				violations.add("Task " + id + " is scheduled for " + duration + " minutes instead of " + instance.getTask(id).getDuration());
		}
		for(Integer id : instance.getCallbacks().keySet())
			if(!count.containsKey(id)) violations.add("Callback " + id + " is not scheduled");
		for(Integer id : count.keySet()) {
			if(count.get(id) > 1) violations.add("Task " + id + " is scheduled " + count.get(id) + " times");
			if(!instance.getTasks().containsKey(id) && !instance.getCallbacks().containsKey(id) && !instance.getDummies().containsKey(id))
				violations.add("Unknown task " + id + " in a route");
		}

		// Route feasibility
		for(int r = 0; r < routes.size(); r++) {
			Route route = routes.get(r);
			int n = route.getRouteTasks().size();
			if(n == 0) continue;
			if(route.getStartTimes().size() != n || route.getEndTimes().size() != n) {
				violations.add("Route " + r + " has inconsistent start/end times");
				continue;
			}
			// Only high priority callbacks may end after the shift (overtime)
			for(int i = 0; i < n; i++) {
				if(route.getEndTimes().get(i) > shift && !isHighPriorityCallback(route.getRouteTasks().get(i))) {
					violations.add("Route " + r + ": task " + route.getRouteTasks().get(i) + " ends at " + route.getEndTimes().get(i) + " > " + shift);
					break;
				}
			}
			if(route.getStartTimes().get(0) < 0) violations.add("Route " + r + " starts before 0");
			for(int i = 0; i < n; i++) {
				Task task = getTask(route.getRouteTasks().get(i));
				int piece = route.getEndTimes().get(i) - route.getStartTimes().get(i);
				boolean split = instance.getTasks().containsKey(task.getTaskID()) || instance.getDummies().containsKey(task.getTaskID());
				if(split ? (piece < 0 || piece > task.getDuration()) : piece != task.getDuration())
					violations.add("Route " + r + ": task " + task.getTaskID() + " has wrong duration");
				if(i > 0) {
					Task prev = getTask(route.getRouteTasks().get(i - 1));
					int trav = instance.getTravTime(prev.getLocation(), task.getLocation());
					if(route.getStartTimes().get(i) < route.getEndTimes().get(i - 1) + trav)
						violations.add("Route " + r + ": task " + task.getTaskID() + " starts at " + route.getStartTimes().get(i)
								+ " before " + (route.getEndTimes().get(i - 1) + trav) + " (previous end + travel)");
				}
			}
		}

		// Travel, work and waiting times of each route must match its schedule
		for(int r = 0; r < routes.size(); r++) {
			Route route = routes.get(r);
			int n = route.getRouteTasks().size();
			if(n == 0 || route.getStartTimes().size() != n || route.getEndTimes().size() != n) continue;
			int travel = route.getTotalRedirection(), work = 0;
			for(int i = 0; i < n; i++) {
				work += route.getEndTimes().get(i) - route.getStartTimes().get(i);
				if(i > 0) travel += instance.getTravTime(getTask(route.getRouteTasks().get(i - 1)).getLocation(), getTask(route.getRouteTasks().get(i)).getLocation());
			}
			int wait = route.getEndTimes().get(n - 1) - route.getStartOffset() - travel - work;
			if(route.getTravelTime() != travel) violations.add("Route " + r + " reports travel time " + route.getTravelTime() + " but its schedule gives " + travel);
			if(route.getWorkingTime() != work) violations.add("Route " + r + " reports working time " + route.getWorkingTime() + " but its schedule gives " + work);
			if(route.getWaitingTime() != wait) violations.add("Route " + r + " reports waiting time " + route.getWaitingTime() + " but its schedule gives " + wait);
		}

		// Mapping of routes to (resource, day)
		int[][] matrix = solution.getResourceDayRoute();
		int[] mapped = new int[routes.size()];
		int[] mappedDay = new int[routes.size()];
		for(int i = 0; i < matrix.length; i++) {
			for(int j = 0; j < matrix[i].length; j++) {
				int r = matrix[i][j];
				if(r >= 0) {
					if(r >= routes.size()) violations.add("Resource " + i + ", day " + j + " holds unknown route " + r);
					else { mapped[r]++; mappedDay[r] = j; }
				}
			}
		}
		for(int r = 0; r < routes.size(); r++) {
			if(routes.get(r).getRouteTasks().isEmpty()) continue;
			if(mapped[r] != 1) violations.add("Route " + r + " is mapped to " + mapped[r] + " (resource, day) slots");
			else {
				ArrayList<Integer> byDay = solution.getRoutesByDay(mappedDay[r]);
				if(byDay == null || !byDay.contains(r)) violations.add("Route " + r + " is missing in routesByDay(" + mappedDay[r] + ")");
			}
		}

		// A dummy must start after the piece it came from ended
		for(Integer dummy : instance.getDummies().keySet()) {
			Integer rd = routeOf.get(dummy), rs = routeOf.get(instance.getDummySource(dummy));
			if(rd == null || rs == null || mapped[rd] != 1 || mapped[rs] != 1) continue;
			int startDummy = routes.get(rd).getStartTimes().get(routes.get(rd).getRouteTasks().indexOf(dummy));
			int endSource = routes.get(rs).getEndTimes().get(routes.get(rs).getRouteTasks().indexOf(instance.getDummySource(dummy)));
			if(mappedDay[rd] < mappedDay[rs] || (mappedDay[rd] == mappedDay[rs] && startDummy < endSource))
				violations.add("Dummy " + dummy + " starts before the suspended piece " + instance.getDummySource(dummy) + " ended");
		}

		// Callbacks served on the right day and not before they occur
		int shiftEnd = shift;
		for(Task callback : instance.getCallbacks().values()) {
			Integer r = routeOf.get(callback.getTaskID());
			if(r == null || mapped[r] != 1) continue;
			int day = callback.getTimeEvent() / 1440;
			int t = callback.getTimeEvent() % 1440;
			int duration = callback.getDuration();
			boolean pair = instance.isCollaboration(callback.getTaskID()) && instance.getCallbacks().containsKey(instance.getCollabPair(callback.getTaskID()));
			if(pair) duration = Math.max(duration, instance.getCallback(instance.getCollabPair(callback.getTaskID())).getDuration());
			boolean high = !pair && isHighPriorityCallback(callback.getTaskID());
			if(!high && (t >= shiftEnd || t + duration > shiftEnd)) { day++; t = 0; }
			// A callback that no FSE can serve on its day is deferred dynamically to a later day (start >= 0 there).
			// High priority callbacks are never deferred.
			if(high ? mappedDay[r] != day : mappedDay[r] < day)
				violations.add("Callback " + callback.getTaskID() + " served on day " + mappedDay[r] + " instead of day " + day);
			if(mappedDay[r] > day) t = 0;
			int pos = routes.get(r).getRouteTasks().indexOf(callback.getTaskID());
			if(routes.get(r).getStartTimes().get(pos) < t)
				violations.add("Callback " + callback.getTaskID() + " starts at " + routes.get(r).getStartTimes().get(pos) + " before its call time " + t);
		}

		// Collaborations: same day is a violation, different end times only a warning
		for(Integer a : instance.getCollaborations().keySet()) {
			int b = instance.getCollabPair(a);
			if(a > b) continue;
			Integer ra = routeOf.get(a), rb = routeOf.get(b);
			if(ra == null || rb == null || mapped[ra] != 1 || mapped[rb] != 1) continue;
			int ea = routes.get(ra).getEndTimes().get(routes.get(ra).getRouteTasks().indexOf(a));
			int eb = routes.get(rb).getEndTimes().get(routes.get(rb).getRouteTasks().indexOf(b));
			if(ra.equals(rb)) violations.add("Collaborative tasks " + a + " and " + b + " are on the same route " + ra);
			if(ea != eb) violations.add("Collaborative tasks " + a + " and " + b + " end at different times (" + ea + " vs " + eb + ")");
			if(mappedDay[ra] != mappedDay[rb])
				violations.add("Collaborative tasks " + a + " (day " + mappedDay[ra] + ") and " + b + " (day " + mappedDay[rb] + ") are on different days");
		}

		return violations;
	}
}
