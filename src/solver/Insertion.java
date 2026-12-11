package solver;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Hashtable;

import problem.*;

public class Insertion {
	private Instance instance;
	private int numLocations;

	private int[][] nearestDist;
	private int[][] nearestTimeFrom;
	private int[][] nearestTimeTo;

	private Hashtable<Integer, ArrayList<Integer>> tasksByLocation;
	private ArrayList<Integer> tasksByDuration;
	private int[] locationsByDemand;

	public Insertion(Instance instance) {
		this.instance = instance;
		this.numLocations = instance.getLocations();

		this.nearestDist = new int[numLocations][numLocations - 1];
		this.nearestTimeFrom = new int[numLocations][numLocations - 1];
		this.nearestTimeTo = new int[numLocations][numLocations - 1];
		this.tasksByLocation = new Hashtable<Integer, ArrayList<Integer>>(numLocations);
		this.tasksByDuration = new ArrayList<Integer>();
		this.locationsByDemand = new int[numLocations];

		init();
	}

	public Solution solveByDuration() {
		Solution insertionSolution = new Solution(instance.getMandays(), instance.getShiftDuration());

		ArrayList<Integer> tasksToSchedule = new ArrayList<Integer>(tasksByDuration);

		int usedRoutes = 0;
		int currentPosition = 0;

		Route route = new Route(instance.getShiftDuration());

		while (!tasksToSchedule.isEmpty() && usedRoutes <= instance.getMandays()) {

			if (route.getRouteTasks().isEmpty()) {
				usedRoutes++;
				int task = tasksToSchedule.get(0);
				if (instance.getTask(task).getDuration() <= route.getAvailableTime()) {
					route.addTask(task, 0, 0, 0, instance.getTask(task).getDuration());

					currentPosition = instance.getTask(task).getLocation();

					tasksToSchedule.remove(0);
				} else {
					System.out.println("Error: Task " + task + " duration is longer than scheduled shifts.");
				}
			} else {
				ArrayList<Integer> feasibleTasks = getFeasibleTasksToSchedule(tasksToSchedule, currentPosition,
						route.getTotalTime(), route.getCapacityTime());
				if (!feasibleTasks.isEmpty()) {
					int task = feasibleTasks.get(0);

					int distance = instance.getDistance(currentPosition, instance.getTask(task).getLocation());
					int travTime = instance.getTravTime(currentPosition, instance.getTask(task).getLocation());

					route.addTask(task, distance, travTime, 0, instance.getTask(task).getDuration());

					currentPosition = instance.getTask(task).getLocation();

					tasksToSchedule.remove((Integer) task);
				} else {
					insertionSolution.getRoutes().add(route);
					route = new Route(instance.getShiftDuration());
				}
			}

		}

		insertionSolution.getRoutes().add(route);

		return insertionSolution;
	}

	public Solution solveByDistance() {

		Solution insertionSolution = new Solution(instance.getMandays(), instance.getShiftDuration());

		ArrayList<Integer> tasksToSchedule = new ArrayList<Integer>(tasksByDuration);

		int usedRoutes = 0;
		int currentPosition = 0;
		int currentLocationIndex = 0;

		Route route = new Route(instance.getShiftDuration());

		while (!tasksToSchedule.isEmpty() && usedRoutes <= instance.getMandays()
				&& currentLocationIndex < numLocations) {

			if (route.getRouteTasks().isEmpty()) {
				usedRoutes++;

				int selectedLocation = locationsByDemand[currentLocationIndex];
				boolean foundTask = false;
				int task;
				do {
					int i = 0;

					do {
						task = tasksToSchedule.get(i++);
						if (instance.getTask(task).getLocation() == selectedLocation) {
							foundTask = true;
							break;
						}
					} while (i < tasksToSchedule.size());

					if (!foundTask)
						selectedLocation = locationsByDemand[++currentLocationIndex];

				} while (!foundTask);

				if (instance.getTask(task).getDuration() <= route.getAvailableTime()) {
					route.addTask(task, 0, 0, 0, instance.getTask(task).getDuration());

					currentPosition = instance.getTask(task).getLocation();

					tasksToSchedule.remove((Integer) task);

					if (instance.getCollaborations().contains(task)) {
						route.setCollaborative(true);
						int supportTask = instance.getCollabPair(task);
						Route supportRoute = new Route(instance.getShiftDuration());
						completeRouteBackwards(supportRoute, tasksToSchedule, supportTask, route.getLastEndTime());
						completeRouteForward(insertionSolution, supportRoute, tasksToSchedule, currentPosition);
						supportRoute.setCollaborative(true);
						insertionSolution.getRoutes().add(supportRoute);
					}
				} else {
					System.out.println("Error: Task " + task + " duration is longer than scheduled shifts.");
				}
			} else {
				completeRouteForward(insertionSolution, route, tasksToSchedule, currentPosition);
				insertionSolution.getRoutes().add(route);
				route = new Route(instance.getShiftDuration());
			}

		}

		insertionSolution.getRoutes().add(route);

		mappingResourcesToRoutes(insertionSolution, instance.getResources());

		return insertionSolution;
	}

	private void completeRouteBackwards(Route supportRoute, ArrayList<Integer> tasksToSchedule, int supportTask,
			int endTime) {
		ArrayList<Integer> previousTasks = new ArrayList<Integer>();
		ArrayList<Integer> localTasksToSchedule = new ArrayList<Integer>(tasksToSchedule);

		previousTasks.add(supportTask);
		localTasksToSchedule.remove((Integer) supportTask);

		int currentPosition = instance.getTask(supportTask).getLocation();
		int duration = instance.getTask(supportTask).getDuration();
		int endPrevTime = endTime;

		ArrayList<Integer> feasibleTasks = getFeasiblePreviousTasks(localTasksToSchedule, currentPosition, endTime,
				duration);

		while (!feasibleTasks.isEmpty()) {
			int task;
			int i = 0;
			do {
				task = feasibleTasks.get(i++);
			} while (instance.getCollaborations().contains(task) && i < feasibleTasks.size());

			if (instance.getCollaborations().contains(task))
				break;

			int travTime = instance.getTravTime(instance.getTask(task).getLocation(), currentPosition);
			endPrevTime = endPrevTime - duration - travTime;
			duration = instance.getTask(task).getDuration();
			currentPosition = instance.getTask(task).getLocation();

			previousTasks.add(task);
			localTasksToSchedule.remove((Integer) task);

			feasibleTasks = getFeasiblePreviousTasks(localTasksToSchedule, currentPosition, endPrevTime, duration);
		}

		int distance = 0;
		int travTime = 0;
		int waitTime = 0;
		if (previousTasks.size() > 1) {
			supportRoute.addTask(previousTasks.get(previousTasks.size() - 1), 0, 0, 0,
					instance.getTask(previousTasks.get(previousTasks.size() - 1)).getDuration());
			tasksToSchedule.remove(previousTasks.get(previousTasks.size() - 1));
			for (int i = previousTasks.size() - 2; i > 0; i--) {
				distance = instance.getDistance(instance.getTask(previousTasks.get(i + 1)).getLocation(),
						instance.getTask(previousTasks.get(i)).getLocation());
				travTime = instance.getTravTime(instance.getTask(previousTasks.get(i + 1)).getLocation(),
						instance.getTask(previousTasks.get(i)).getLocation());
				supportRoute.addTask(previousTasks.get(i), distance, travTime, 0,
						instance.getTask(previousTasks.get(i)).getDuration());
				tasksToSchedule.remove(previousTasks.get(i));
			}
			distance = instance.getDistance(instance.getTask(previousTasks.get(1)).getLocation(),
					instance.getTask(supportTask).getLocation());
			travTime = instance.getTravTime(instance.getTask(previousTasks.get(1)).getLocation(),
					instance.getTask(supportTask).getLocation());
			waitTime = endTime - instance.getTask(supportTask).getDuration() - supportRoute.getLastEndTime() - travTime;
		} else {
			waitTime = endTime - instance.getTask(supportTask).getDuration();
		}

		supportRoute.addTask(supportTask, distance, travTime, waitTime, instance.getTask(supportTask).getDuration());
		tasksToSchedule.remove((Integer) supportTask);

	}

	private void completeRouteForward(Solution insertionSolution, Route route, ArrayList<Integer> tasksToSchedule,
			int currentPosition) {

		ArrayList<Integer> feasibleTasks = getFeasibleTasksToSchedule(tasksToSchedule, currentPosition,
				route.getTotalTime(), route.getCapacityTime());
		while (!feasibleTasks.isEmpty()) {
			int task = feasibleTasks.get(0);

			int distance = instance.getDistance(currentPosition, instance.getTask(task).getLocation());
			int travTime = instance.getTravTime(currentPosition, instance.getTask(task).getLocation());

			route.addTask(task, distance, travTime, 0, instance.getTask(task).getDuration());

			currentPosition = instance.getTask(task).getLocation();

			tasksToSchedule.remove((Integer) task);

			if (instance.getCollaborations().contains(task)) {
				route.setCollaborative(true);
				int supportTask = instance.getCollabPair(task);
				Route supportRoute = new Route(instance.getShiftDuration());

				completeRouteBackwards(supportRoute, tasksToSchedule, supportTask, route.getLastEndTime());
				completeRouteForward(insertionSolution, supportRoute, tasksToSchedule, currentPosition);
				supportRoute.setCollaborative(true);
				insertionSolution.getRoutes().add(supportRoute);
			}

			feasibleTasks = getFeasibleTasksToSchedule(tasksToSchedule, currentPosition, route.getTotalTime(),
					route.getCapacityTime());
		}
	}
	
	public void completeRouteForwardCallback(Route route, ArrayList<Integer> tasksToSchedule,
			int currentPosition) { 

		ArrayList<Integer> feasibleTasks = feasibleDisplacedTasks(tasksToSchedule, currentPosition, route);
		while (!feasibleTasks.isEmpty()) {
			int task = feasibleTasks.get(0);

			Task taskData = getTaskOrCallback(task);
			
			int distance = instance.getDistance(currentPosition, taskData.getLocation());
			int travTime = instance.getTravTime(currentPosition, taskData.getLocation());

			route.addTask(task, distance, travTime, 0, taskData.getDuration());

			currentPosition = taskData.getLocation();

			tasksToSchedule.remove((Integer) task);

			feasibleTasks = feasibleDisplacedTasks(tasksToSchedule, currentPosition, route);
		}
	}
	
	// Feasible tasks ranked by travel time from the current position (tasks at the current location first).
	// Capacity is measured by the end time of the route.
	private ArrayList<Integer> feasibleDisplacedTasks(ArrayList<Integer> tasksToSchedule, int currentPosition, Route route) {
		ArrayList<Integer> feasible = new ArrayList<Integer>();
		for(Integer task : tasksByLocation.get(currentPosition)) {
			if(tasksToSchedule.contains(task)
					&& route.getLastEndTime() + instance.getTravTime(currentPosition, currentPosition) + getTaskOrCallback(task).getDuration() <= route.getCapacityTime())
				feasible.add(task);
		}
		feasible.addAll(getFeasibleTasksToSchedule(tasksToSchedule, currentPosition, route.getLastEndTime(), route.getCapacityTime()));
		return feasible;
	}
	
	// Store last selected route for use by Simulation
	private int lastSelectedRoute = -1;
	private int callbackRoutesCreated = 0;
	private int displacedRoutesCreated = 0;

	public int getLastSelectedRoute() {
		return lastSelectedRoute;
	}
	
	public int getCallbackRoutesCreated() {
		return callbackRoutesCreated;
	}
	
	public int getDisplacedRoutesCreated() {
		return displacedRoutesCreated;
	}
	
	// A candidate route that results from inserting a callback into an existing route
	private static class Candidate {
		int routeIndex;
		Route old;
		Route route;
		int travelFromCurrent;
		int callbackStart;
		ArrayList<Integer> displaced;
		boolean feasible;
		
		// Build parameters
		int prefixLast;		// index of the last job of the old route that stays before the callback (-1: none)
		int minStart = -1;	// the callback cannot start before this time (synchronised pair), -1: no restriction
		int cutEnd = -1;	// end time of the last job of the prefix if it is suspended (-1: not suspended)
		ArrayList<Integer> kept;
		int position;
		int startLocation;
		int suspendedJob = -1;
		int remainder;
	}
	
	private int suspensions = 0;
	private int dummiesCreated = 0;
	private int displacedCallbacksDeferred = 0;
	private Hashtable<Integer, int[]> callTimes = new Hashtable<Integer, int[]>();
	
	public int getSuspensions() {
		return suspensions;
	}
	
	// Pending callbacks displaced to a later day (not deferred before)
	public int getDisplacedCallbacksDeferred() {
		return displacedCallbacksDeferred;
	}
	
	public int getDummiesCreated() {
		return dummiesCreated;
	}
	
	// Day and local time (after any deferral) at which each callback was handled
	public Hashtable<Integer, int[]> getCallTimes() {
		return callTimes;
	}

	// Schedules a callback that occurs on working day dayEvent at local time t (minutes since shift start).
	// Returns the planned tasks that were displaced and could not be rescheduled in the same route,
	// or null if the callback cannot be served on that day.
	public ArrayList<Integer> scheduleCallback(Solution solution, Task callback, int dayEvent, int t) {
		callTimes.put(callback.getTaskID(), new int[] { dayEvent, t });
		boolean high = callback.getPriority() == 3;
		ArrayList<Integer> affectedRoutes = solution.getRoutesByDay(dayEvent);

		Candidate best = null;
		for(Integer routeIndex : affectedRoutes) {
			Route old = solution.getRoutes().get(routeIndex);
			if(old.getRouteTasks().isEmpty()) continue;
			Candidate cand = buildCandidate(old, routeIndex, callback, t, high, -1);
			if(!cand.feasible) continue;
			boolean better;
			if(best == null) better = true;
			else if(high && cand.callbackStart != best.callbackStart) better = cand.callbackStart < best.callbackStart;
			else if(cand.travelFromCurrent != best.travelFromCurrent) better = cand.travelFromCurrent < best.travelFromCurrent;
			else better = cand.routeIndex < best.routeIndex;
			if(better) best = cand;
		}
		
		// A high priority callback is always served on its day. If no route (nor a new route on a free FSE) can serve
		// it within the shift, the FSE that minimises response time + overtime serves it, possibly after the shift end
		if(best == null && high && (!hasFreeSlot(solution, dayEvent) || t + callback.getDuration() > instance.getShiftDuration())) {
			best = selectWithOvertime(solution, affectedRoutes, callback, dayEvent, t);
			if(best == null && !hasFreeSlot(solution, dayEvent)) {
				System.err.println("Error: high priority callback " + callback.getTaskID() + " cannot be served on day " + dayEvent);
				return null;
			}
		}

		ArrayList<Integer> tasksToSchedule = new ArrayList<Integer>();

		if(best != null) {
			tasksToSchedule = commitCandidate(solution, best, callback, t, dayEvent);
		} else {
			// No route of this day can serve the callback: create a new route for a free FSE
			// (null is returned if there is none, so the callback can be deferred)
			if(!hasFreeSlot(solution, dayEvent)) return null;
			Route route = new Route(instance.getShiftDuration());
			route.setStartOffset(t);
			route.addTask(callback.getTaskID(), 0, 0, 0, callback.getDuration());
			this.lastSelectedRoute = registerRoute(solution, route, dayEvent);
			if(this.lastSelectedRoute < 0) System.err.println("Error: no free FSE on day " + dayEvent + " for callback " + callback.getTaskID());
			else {
				callbackRoutesCreated++;
				System.out.println("New route " + this.lastSelectedRoute + " created for callback " + callback.getTaskID());
			}
		}

		return tasksToSchedule;
	}
	
	// Replaces the route by the candidate: handles the dummy job of a suspension, gap filling and the completion of the
	// route with displaced tasks. Returns the displaced tasks that remain to be rescheduled.
	private ArrayList<Integer> commitCandidate(Solution solution, Candidate best, Task callback, int t, int dayEvent) {
		ArrayList<Integer> tasksToSchedule = best.displaced;
		Route chosen = best.route;
		int dummyId = -1;
		boolean dummyPending = false;
		if(best.suspendedJob >= 0) {
			// The remaining part of the suspended job becomes a dummy job
			suspensions++;
			Task job = getTaskOrCallback(best.suspendedJob);
			dummyId = instance.addDummyTask(best.suspendedJob, job.getLocation(), best.remainder);
			tasksByLocation.get(job.getLocation()).add(dummyId);
			dummiesCreated++;
			Route withDummy = tryBuild(best, callback, t, best.position, dummyId);
			if(withDummy != null && withDummy.getLastEndTime() <= withDummy.getCapacityTime()) chosen = withDummy;
			else dummyPending = true;
			System.out.println("Job " + best.suspendedJob + " suspended at " + t + ", dummy " + dummyId + " (" + best.remainder + " min) created");
		}
		Route route = fillGaps(chosen, tasksToSchedule, callback.getTaskID());
		solution.getRoutes().set(best.routeIndex, route);
		this.lastSelectedRoute = best.routeIndex;
		int lastTaskIndex = route.getRouteTasks().get(route.getRouteTasks().size() - 1);
		completeRouteForwardCallback(route, tasksToSchedule, getTaskOrCallback(lastTaskIndex).getLocation());
		if(dummyPending) placeDummyLater(solution, dummyId, dayEvent, best.routeIndex, tasksToSchedule);
		if(!tasksToSchedule.isEmpty()) System.out.println("Displaced tasks remaining: " + tasksToSchedule);
		return tasksToSchedule;
	}
	
	private int pairFreeSlots = 0;
	
	// A plan for a pair of collaborative callbacks: job a on route ra, job b on route rb (-1: new route)
	private static class PairPlan {
		int ra, rb;
		Candidate ca, cb;
		int end;
		int travel;
	}
	
	// Schedules two collaborative callbacks on two different FSEs of day dayEvent: both jobs end at the same time E.
	// The longer job starts at the later of the two individual earliest starts, the shorter one starts at E - duration.
	// Displaced tasks are rescheduled here.
	// Returns false if the pair cannot be served on that day (it must then be deferred).
	public boolean scheduleCollaborativeCallbacks(Solution solution, Task a, Task b, int dayEvent, int t) {
		callTimes.put(a.getTaskID(), new int[] { dayEvent, t });
		callTimes.put(b.getTaskID(), new int[] { dayEvent, t });
		// The pair is high priority if either job is
		boolean high = a.getPriority() == 3 || b.getPriority() == 3;
		
		pairFreeSlots = 0;
		for(int[] row : solution.getResourceDayRoute())
			if(row[dayEvent] == -1) pairFreeSlots++;
		
		ArrayList<Integer> routes = new ArrayList<Integer>();
		for(Integer routeIndex : solution.getRoutesByDay(dayEvent))
			if(!solution.getRoutes().get(routeIndex).getRouteTasks().isEmpty()) routes.add(routeIndex);
		
		// Individual candidates (earliest start of each job on each route)
		Candidate[][] indiv = new Candidate[2][routes.size()];
		for(int i = 0; i < routes.size(); i++) {
			indiv[0][i] = buildCandidate(solution.getRoutes().get(routes.get(i)), routes.get(i), a, t, high, -1);
			indiv[1][i] = buildCandidate(solution.getRoutes().get(routes.get(i)), routes.get(i), b, t, high, -1);
		}
		
		PairPlan best = null;
		// 1. Two existing routes
		for(int i = 0; i < routes.size(); i++) {
			for(int j = i + 1; j < routes.size(); j++) {
				best = betterPlan(best, evaluatePair(solution, routes, indiv, a, b, i, j, t), high);
				best = betterPlan(best, evaluatePair(solution, routes, indiv, a, b, j, i, t), high);
			}
		}
		// 2. One existing route and a new route
		for(int i = 0; best == null && i < routes.size(); i++) {
			best = betterPlan(best, evaluatePair(solution, routes, indiv, a, b, i, -1, t), high);
			best = betterPlan(best, evaluatePair(solution, routes, indiv, a, b, -1, i, t), high);
		}
		// 3. Two new routes
		if(best == null) best = evaluatePair(solution, routes, indiv, a, b, -1, -1, t);
		// 4. A high priority pair is always served on its day: if it cannot be served within the shift, overtime is
		// allowed on both routes
		if(best == null && high) best = selectPairWithOvertime(solution, routes, a, b, t);
		
		if(best == null) {
			if(high) System.err.println("Error: high priority collaborative callbacks " + a.getTaskID() + " and " + b.getTaskID() + " cannot be served on day " + dayEvent);
			return false;
		}
		
		System.out.println("Collaborative callbacks " + a.getTaskID() + " and " + b.getTaskID() + " scheduled on routes "
				+ (best.ra >= 0 ? routes.get(best.ra) : "new") + " and " + (best.rb >= 0 ? routes.get(best.rb) : "new") + ", end " + best.end);
		
		ArrayList<Integer> displacedA = new ArrayList<Integer>(), displacedB = new ArrayList<Integer>();
		int routeA = -1, routeB = -1;
		if(best.ra >= 0) {
			displacedA = commitCandidate(solution, best.ca, a, t, dayEvent);
			routeA = best.ca.routeIndex;
		}
		if(best.rb >= 0) {
			displacedB = commitCandidate(solution, best.cb, b, t, dayEvent);
			routeB = best.cb.routeIndex;
		}
		if(best.ra < 0) routeA = newCallbackRoute(solution, a, best.end - a.getDuration(), dayEvent);
		if(best.rb < 0) routeB = newCallbackRoute(solution, b, best.end - b.getDuration(), dayEvent);
		
		if(!displacedA.isEmpty()) rescheduleDisplaced(solution, displacedA, dayEvent, t, routeA);
		if(!displacedB.isEmpty()) rescheduleDisplaced(solution, displacedB, dayEvent, t, routeB);
		this.lastSelectedRoute = routeB;
		return true;
	}
	
	private int newCallbackRoute(Solution solution, Task callback, int start, int dayEvent) {
		Route route = new Route(instance.getShiftDuration());
		route.setStartOffset(start);
		route.addTask(callback.getTaskID(), 0, 0, 0, callback.getDuration());
		int routeIndex = registerRoute(solution, route, dayEvent);
		if(routeIndex < 0) System.err.println("Error: no free FSE on day " + dayEvent + " for callback " + callback.getTaskID());
		else {
			callbackRoutesCreated++;
			System.out.println("New route " + routeIndex + " created for callback " + callback.getTaskID());
		}
		return routeIndex;
	}
	
	private PairPlan betterPlan(PairPlan best, PairPlan cand, boolean high) {
		if(cand == null) return best;
		if(best == null) return cand;
		if(high && cand.end != best.end) return cand.end < best.end ? cand : best;
		if(cand.travel != best.travel) return cand.travel < best.travel ? cand : best;
		return cand.end < best.end ? cand : best;
	}
	
	// Selects the plan that minimises response time (start of the longer job - call time) + total overtime of both
	// routes (end of the last job after the shift end), over all pairs of routes of the day with overtime allowed and
	// new routes on free FSEs. Ties: smaller response, then lower route indices (new routes last).
	private PairPlan selectPairWithOvertime(Solution solution, ArrayList<Integer> routes, Task a, Task b, int t) {
		int shift = instance.getShiftDuration();
		Candidate[][] indiv = new Candidate[2][routes.size()];
		for(int i = 0; i < routes.size(); i++) {
			indiv[0][i] = buildCandidate(solution.getRoutes().get(routes.get(i)), routes.get(i), a, t, true, -1, true);
			indiv[1][i] = buildCandidate(solution.getRoutes().get(routes.get(i)), routes.get(i), b, t, true, -1, true);
		}
		PairPlan best = null;
		int bestCost = Integer.MAX_VALUE, bestResponse = Integer.MAX_VALUE;
		for(int i = 0; i <= routes.size(); i++) {
			for(int j = 0; j <= routes.size(); j++) {
				int ia = i < routes.size() ? i : -1, ib = j < routes.size() ? j : -1;
				if(ia >= 0 && ia == ib) continue;
				PairPlan plan = evaluatePair(solution, routes, indiv, a, b, ia, ib, t, true);
				if(plan == null) continue;
				int response = plan.end - Math.max(a.getDuration(), b.getDuration()) - t;
				int overtime = Math.max(0, (ia >= 0 ? plan.ca.route.getLastEndTime() : plan.end) - shift)
						+ Math.max(0, (ib >= 0 ? plan.cb.route.getLastEndTime() : plan.end) - shift);
				int cost = response + overtime;
				// Plans are visited by increasing route indices (new routes last), so ties keep the first one
				if(cost < bestCost || (cost == bestCost && response < bestResponse)) {
					best = plan;
					bestCost = cost;
					bestResponse = response;
				}
			}
		}
		if(best != null) System.out.println("High priority collaborative callbacks " + a.getTaskID() + " and " + b.getTaskID()
				+ " served with overtime " + (bestCost - bestResponse) + " (response " + bestResponse + ")");
		return best;
	}
	
	private PairPlan evaluatePair(Solution solution, ArrayList<Integer> routes, Candidate[][] indiv, Task a, Task b, int ia, int ib, int t) {
		return evaluatePair(solution, routes, indiv, a, b, ia, ib, t, false);
	}
	
	// Plan with job a on routes[ia] and job b on routes[ib] (-1: a new route). Returns null if infeasible.
	// With overtime, the jobs may end after the shift end (only high priority callbacks may)
	private PairPlan evaluatePair(Solution solution, ArrayList<Integer> routes, Candidate[][] indiv, Task a, Task b, int ia, int ib, int t,
			boolean overtime) {
		boolean high = a.getPriority() == 3 || b.getPriority() == 3;
		int startA = t, startB = t, travel = 0;
		if(ia >= 0) {
			if(indiv[0][ia].route == null) return null;
			startA = indiv[0][ia].callbackStart;
			travel += indiv[0][ia].travelFromCurrent;
		}
		if(ib >= 0) {
			if(indiv[1][ib].route == null) return null;
			startB = indiv[1][ib].callbackStart;
			travel += indiv[1][ib].travelFromCurrent;
		}
		int end = Math.max(startA + a.getDuration(), startB + b.getDuration());
		
		// New routes need free (resource, day) slots
		if(((ia < 0 ? 1 : 0) + (ib < 0 ? 1 : 0)) > pairFreeSlots) return null;
		
		for(int iteration = 0; iteration < 10; iteration++) {
			if(!overtime && end > instance.getShiftDuration()) return null;
			Candidate ca = null, cb = null;
			int newEnd = end;
			if(ia >= 0) {
				ca = buildCandidate(solution.getRoutes().get(routes.get(ia)), routes.get(ia), a, t, high, end - a.getDuration(), overtime);
				if(ca.route == null) return null;
				newEnd = Math.max(newEnd, ca.callbackStart + a.getDuration());
			}
			if(ib >= 0) {
				cb = buildCandidate(solution.getRoutes().get(routes.get(ib)), routes.get(ib), b, t, high, end - b.getDuration(), overtime);
				if(cb.route == null) return null;
				newEnd = Math.max(newEnd, cb.callbackStart + b.getDuration());
			}
			if(newEnd != end) {
				end = newEnd;
				continue;
			}
			if((ca != null && !ca.feasible) || (cb != null && !cb.feasible)) return null;
			if(overtime && ((ca != null && !onlyHighPriorityOvertime(ca.route)) || (cb != null && !onlyHighPriorityOvertime(cb.route))))
				return null;
			PairPlan plan = new PairPlan();
			plan.ra = ia;
			plan.rb = ib;
			plan.ca = ca;
			plan.cb = cb;
			plan.end = end;
			plan.travel = travel;
			return plan;
		}
		return null;
	}
	
	// Selects, among all routes of the day with overtime allowed and a new route on a free FSE, the one that minimises
	// response time (start - call time) + overtime (end of the route's last job after the shift end); ties: smaller
	// response, then lower route index. On the selected route the callback follows the current job (and the high
	// priority callbacks already waiting); everything else after it is displaced, except pinned collaborative tasks.
	// Returns null if a new route is the best option (or there is no option).
	private Candidate selectWithOvertime(Solution solution, ArrayList<Integer> affectedRoutes, Task callback, int dayEvent, int t) {
		int shift = instance.getShiftDuration();
		Candidate best = null;
		int bestCost = Integer.MAX_VALUE, bestResponse = Integer.MAX_VALUE;
		for(Integer routeIndex : affectedRoutes) {
			Route old = solution.getRoutes().get(routeIndex);
			if(old.getRouteTasks().isEmpty()) continue;
			Candidate cand = buildCandidate(old, routeIndex, callback, t, true, -1, true);
			if(cand.route == null || !onlyHighPriorityOvertime(cand.route)) continue;
			int response = cand.callbackStart - t;
			int cost = response + Math.max(0, cand.route.getLastEndTime() - shift);
			if(best == null || cost < bestCost || (cost == bestCost && (response < bestResponse
					|| (response == bestResponse && routeIndex < best.routeIndex)))) {
				best = cand;
				bestCost = cost;
				bestResponse = response;
			}
		}
		// A new route starts the callback at t (response 0) and has the highest index
		int newRouteCost = Math.max(0, t + callback.getDuration() - shift);
		if(hasFreeSlot(solution, dayEvent) && (best == null || newRouteCost < bestCost || (newRouteCost == bestCost && bestResponse > 0)))
			best = null;
		if(best != null) System.out.println("High priority callback " + callback.getTaskID() + " served on route " + best.routeIndex
				+ " with overtime " + Math.max(0, best.route.getLastEndTime() - shift) + " (response " + bestResponse + ")");
		else System.out.println("High priority callback " + callback.getTaskID() + " served on a new route with overtime " + newRouteCost);
		return best;
	}
	
	// True if every job of the route that ends after the shift end is a high priority callback
	private boolean onlyHighPriorityOvertime(Route route) {
		for(int i = 0; i < route.getRouteTasks().size(); i++)
			if(route.getEndTimes().get(i) > route.getCapacityTime() && !isHighPriorityCallback(route.getRouteTasks().get(i)))
				return false;
		return true;
	}
	
	// High priority callback, or job of a pair of collaborative callbacks in which either job is high priority
	private boolean isHighPriorityCallback(int id) {
		if(!instance.getCallbacks().containsKey(id)) return false;
		if(instance.getCallback(id).getPriority() == 3) return true;
		int partner = instance.isCollaboration(id) ? instance.getCollabPair(id) : -1;
		return instance.getCallbacks().containsKey(partner) && instance.getCallback(partner).getPriority() == 3;
	}
	
	private Candidate buildCandidate(Route old, int routeIndex, Task callback, int t, boolean high, int minStart) {
		return buildCandidate(old, routeIndex, callback, t, high, minStart, false);
	}
	
	// With overtime, pending medium priority callbacks after the current job are displaced as well, and the route
	// may end after the shift end
	private Candidate buildCandidate(Route old, int routeIndex, Task callback, int t, boolean high, int minStart, boolean overtime) {
		Candidate cand = new Candidate();
		cand.minStart = minStart;
		cand.routeIndex = routeIndex;
		cand.old = old;
		cand.displaced = new ArrayList<Integer>();
		cand.kept = new ArrayList<Integer>();
		
		ArrayList<Integer> tasks = old.getRouteTasks();
		
		// Current task: last task started by time t (the first task if none has started yet)
		int current = 0;
		for(int i = 0; i < tasks.size(); i++)
			if(old.getStartTimes().get(i) <= t) current = i;
		
		// A high priority callback suspends a planned (maintenance) job in progress. A job that has not started
		// yet is simply displaced. Collaborative jobs and callbacks are never suspended.
		int currentId = tasks.get(current);
		boolean suspendable = high && !instance.getCallbacks().containsKey(currentId)
				&& !instance.getCollaborations().containsKey(currentId);
		boolean notStarted = suspendable && old.getStartTimes().get(current) >= t;
		boolean suspend = suspendable && !notStarted && t < old.getEndTimes().get(current);
		
		int scanFrom = current + 1;
		cand.prefixLast = current;
		if(notStarted) {
			cand.prefixLast = current - 1;
			scanFrom = current;
		} else if(suspend) {
			cand.cutEnd = t;
			cand.suspendedJob = currentId;
			cand.remainder = old.getEndTimes().get(current) - t;
		}
		
		// Items after the prefix: callbacks and collaborative tasks are kept (collaborative tasks are
		// pinned to their original start), the other planned tasks are displaced
		for(int i = scanFrom; i < tasks.size(); i++) {
			if((instance.getCallbacks().containsKey(tasks.get(i)) && (!overtime || isHighPriorityCallback(tasks.get(i))))
					|| instance.getCollaborations().containsKey(tasks.get(i)))
				cand.kept.add(i);
			else cand.displaced.add(tasks.get(i));
		}
		
		// Allowed positions of the new callback among the kept items: medium callbacks go after all kept callbacks
		// (FIFO); high callbacks go after the high callbacks and before the medium ones
		int first = 0, last = cand.kept.size();
		boolean mediumFound = false;
		for(int k = 0; k < cand.kept.size(); k++) {
			int id = tasks.get(cand.kept.get(k));
			if(!instance.getCallbacks().containsKey(id) || instance.getCollaborations().containsKey(id)) continue;
			boolean keptHigh = instance.getCallback(id).getPriority() == 3;
			if(!high || keptHigh) first = k + 1;
			if(high && !keptHigh && !mediumFound) {
				mediumFound = true;
				last = k;
			}
		}
		if(last < first) last = first;
		
		cand.startLocation = getTaskOrCallback(tasks.get(0)).getLocation();
		int currentLocation = cand.prefixLast >= 0 ? getTaskOrCallback(tasks.get(cand.prefixLast)).getLocation() : cand.startLocation;
		cand.travelFromCurrent = instance.getTravTime(currentLocation, callback.getLocation());
		cand.feasible = false;
		
		// Earliest position that keeps the pinned tasks at their start
		for(int position = first; position <= last; position++) {
			Route route = tryBuild(cand, callback, t, position, -1);
			if(route != null) {
				cand.route = route;
				cand.position = position;
				cand.feasible = overtime || route.getLastEndTime() <= route.getCapacityTime();
				break;
			}
		}
		return cand;
	}
	
	// Fills the waiting gaps that precede the items placed after the new callback (pinned collaborative tasks, dummy,
	// pending callbacks) with displaced tasks (nearest first, same location included), as long as these items
	// still start at their start time.
	private Route fillGaps(Route old, ArrayList<Integer> displaced, int callbackId) {
		ArrayList<Integer> tasks = old.getRouteTasks();
		int callbackPosition = tasks.indexOf(callbackId);
		if(callbackPosition == tasks.size() - 1 || displaced.isEmpty()) return old;
		
		Route route = new Route(old.getCapacityTime());
		route.setCollaborative(old.isCollaborative());
		route.setStartOffset(old.getStartOffset());
		
		int lastLocation = -1;
		for(int k = 0; k < tasks.size(); k++) {
			Task task = getTaskOrCallback(tasks.get(k));
			if(k > callbackPosition) {
				// gap before the next item
				int nextStart = old.getStartTimes().get(k);
				while(true) {
					int bestTask = -1, bestTravel = Integer.MAX_VALUE;
					for(Integer candidate : displaced) {
						Task data = getTaskOrCallback(candidate);
						int trav = instance.getTravTime(lastLocation, data.getLocation());
						int end = route.getLastEndTime() + trav + data.getDuration();
						if(end + instance.getTravTime(data.getLocation(), task.getLocation()) <= nextStart
								&& end <= old.getCapacityTime() && trav < bestTravel) {
							bestTravel = trav;
							bestTask = candidate;
						}
					}
					if(bestTask < 0) break;
					Task data = getTaskOrCallback(bestTask);
					route.addTask(bestTask, instance.getDistance(lastLocation, data.getLocation()), bestTravel, 0, data.getDuration());
					lastLocation = data.getLocation();
					displaced.remove((Integer) bestTask);
				}
			}
			int distance = 0, travTime = 0;
			if(lastLocation >= 0) {
				distance = instance.getDistance(lastLocation, task.getLocation());
				travTime = instance.getTravTime(lastLocation, task.getLocation());
			}
			int arrival = route.getLastEndTime() + travTime;
			int duration = old.getEndTimes().get(k) - old.getStartTimes().get(k);
			int credit = 0;
			if(k > 0 && route.getRouteTasks().get(route.getRouteTasks().size() - 1).equals(tasks.get(k - 1)))
				credit = Math.min(old.getRedirection(k), old.getStartTimes().get(k) - arrival);
			route.addTask(tasks.get(k), distance, travTime, old.getStartTimes().get(k) - arrival, duration, credit);
			lastLocation = task.getLocation();
		}
		return route;
	}
	
	// Builds the route: prefix up to the last kept job (possibly cut by a suspension), kept items, the new callback
	// before kept[position] and, if dummyId >= 0, the dummy right after the last callback.
	// Returns null if a pinned collaborative task could not start at its original start time.
	private Route tryBuild(Candidate c, Task callback, int t, int position, int dummyId) {
		Route old = c.old;
		ArrayList<Integer> tasks = old.getRouteTasks();
		
		Route route = new Route(old.getCapacityTime());
		route.setCollaborative(old.isCollaborative());
		route.setStartOffset(old.getStartOffset());
		
		// Order of the items: index in the old route, -1 for the new callback, -2 for the dummy
		ArrayList<Integer> order = new ArrayList<Integer>();
		for(int i = 0; i <= c.prefixLast; i++) order.add(i);
		for(int k = 0; k < position; k++) order.add(c.kept.get(k));
		order.add(-1);
		for(int k = position; k < c.kept.size(); k++) order.add(c.kept.get(k));
		if(dummyId >= 0) {
			int lastCallback = c.prefixLast;
			for(int k = c.prefixLast + 1; k < order.size(); k++)
				if(order.get(k) == -1 || (order.get(k) >= 0 && instance.getCallbacks().containsKey(tasks.get(order.get(k)))
						&& !instance.getCollaborations().containsKey(tasks.get(order.get(k)))))
					lastCallback = k;
			order.add(lastCallback + 1, -2);
		}
		
		int lastLocation = -1;
		
		for(int k = 0; k < order.size(); k++) {
			int o = order.get(k);
			int id, duration, originalStart = -1;
			boolean pinned = false;
			if(o >= 0) {
				id = tasks.get(o);
				originalStart = old.getStartTimes().get(o);
				duration = old.getEndTimes().get(o) - originalStart;
				if(o == c.prefixLast && c.cutEnd >= 0) duration = c.cutEnd - originalStart;
				pinned = o > c.prefixLast && instance.getCollaborations().containsKey(id);
			} else if(o == -1) {
				id = callback.getTaskID();
				duration = callback.getDuration();
			} else {
				id = dummyId;
				duration = instance.getDummy(dummyId).getDuration();
			}
			Task task = getTaskOrCallback(id);
			
			// No job before: the FSE has not logged in yet and does so at the location of its first job
			if(k == 0 && c.prefixLast < 0)
				route.setStartOffset(o == -1 ? Math.max(t, c.minStart) : originalStart);
			
			int distance = 0, travTime = 0;
			if(lastLocation >= 0) {
				distance = instance.getDistance(lastLocation, task.getLocation());
				travTime = instance.getTravTime(lastLocation, task.getLocation());
			}
			int arrival = route.getLastEndTime() + travTime;
			int start;
			int redirection = 0;
			if(o == -1) {
				// The callback was unknown before t, so it cannot start before t + travel time
				start = Math.max(Math.max(arrival, t + travTime), c.minStart);
				c.callbackStart = start;
				// An FSE that finished its job and was travelling to the next one is redirected: the time
				// already spent travelling counts as travel time instead of waiting time
				if(k == c.prefixLast + 1 && c.prefixLast >= 0 && c.cutEnd < 0 && c.prefixLast + 1 < tasks.size()) {
					// The FSE left the finished job when it had to, to reach the next job at its start time
					int nextLocation = getTaskOrCallback(tasks.get(c.prefixLast + 1)).getLocation();
					int travelToNext = instance.getTravTime(lastLocation, nextLocation);
					int departure = old.getStartTimes().get(c.prefixLast + 1) - travelToNext;
					redirection = Math.max(0, Math.min(t - departure, travelToNext));
					redirection = Math.min(redirection, start - arrival);
				}
			} else if(o == -2) {
				start = arrival;
			} else {
				if(pinned && arrival > originalStart) return null;
				start = Math.max(arrival, originalStart);
			}
			// A redirection credit stays valid as long as the previous job is the same as before
			if(o >= 0 && k > 0 && order.get(k - 1) == o - 1)
				redirection = Math.min(old.getRedirection(o), start - arrival);
			route.addTask(id, distance, travTime, start - arrival, duration, redirection);
			lastLocation = task.getLocation();
		}
		return route;
	}
	
	// The dummy job did not fit in the route: it becomes the first job of the same FSE on the next working day
	// (or of the first following day on which it can be inserted). If there is none, it is returned as displaced task.
	private void placeDummyLater(Solution solution, int dummyId, int day, int selectedRoute, ArrayList<Integer> displacedOut) {
		int[][] matrix = solution.getResourceDayRoute();
		int days = matrix[0].length;
		int resource = -1;
		for(int r = 0; r < matrix.length; r++)
			if(matrix[r][day] == selectedRoute) resource = r;
		
		Task dummy = instance.getDummy(dummyId);
		for(int d = day + 1; resource >= 0 && d < days; d++) {
			int routeIndex = matrix[resource][d];
			if(routeIndex < 0) {
				Route route = new Route(instance.getShiftDuration());
				route.addTask(dummyId, 0, 0, 0, dummy.getDuration());
				solution.getRoutes().add(route);
				matrix[resource][d] = solution.getRoutes().size() - 1;
				solution.getRoutesByDay(d).add(solution.getRoutes().size() - 1);
				displacedRoutesCreated++;
				System.out.println("  Dummy " + dummyId + " placed in new route " + matrix[resource][d] + " on day " + d);
				return;
			}
			ArrayList<Integer> displaced = new ArrayList<Integer>();
			Route rebuilt = insertFront(solution.getRoutes().get(routeIndex), dummyId, displaced);
			if(rebuilt == null) continue;
			solution.getRoutes().set(routeIndex, rebuilt);
			System.out.println("  Dummy " + dummyId + " placed first in route " + routeIndex + " on day " + d);
			if(!displaced.isEmpty()) rescheduleDisplaced(solution, displaced, d, 0, routeIndex);
			return;
		}
		displacedOut.add(dummyId);
	}
	
	// Inserts a job at the front of a route. Planned tasks that no longer fit are displaced; callbacks may start
	// later but not earlier than before; collaborative tasks keep their start. Returns null if impossible.
	private Route insertFront(Route old, int jobId, ArrayList<Integer> displacedOut) {
		ArrayList<Integer> tasks = old.getRouteTasks();
		Route route = new Route(old.getCapacityTime());
		route.setCollaborative(old.isCollaborative());
		route.setStartOffset(old.getStartOffset());
		
		Task job = getTaskOrCallback(jobId);
		if(route.getLastEndTime() + job.getDuration() > route.getCapacityTime()) return null;
		route.addTask(jobId, 0, 0, 0, job.getDuration());
		int lastLocation = job.getLocation();
		
		for(int i = 0; i < tasks.size(); i++) {
			int id = tasks.get(i);
			Task task = getTaskOrCallback(id);
			int duration = old.getEndTimes().get(i) - old.getStartTimes().get(i);
			int travTime = instance.getTravTime(lastLocation, task.getLocation());
			int arrival = route.getLastEndTime() + travTime;
			int start;
			if(instance.getCollaborations().containsKey(id)) {
				if(arrival > old.getStartTimes().get(i)) return null;
				start = old.getStartTimes().get(i);
			} else if(instance.getCallbacks().containsKey(id)) {
				start = Math.max(arrival, old.getStartTimes().get(i));
				if(start + duration > route.getCapacityTime()) return null;
			} else {
				start = arrival;
				if(start + duration > route.getCapacityTime()) {
					displacedOut.add(id);
					continue;
				}
			}
			route.addTask(id, instance.getDistance(lastLocation, task.getLocation()), travTime, start - arrival, duration);
			lastLocation = task.getLocation();
		}
		return route;
	}
	
	// Adds a new route to the solution and assigns it to the free (resource, day) slot with the lowest resource index.
	// Returns the route index or -1 if there is no free slot on that day.
	private int registerRoute(Solution solution, Route route, int day) {
		int[][] matrix = solution.getResourceDayRoute();
		for(int resource = 0; resource < matrix.length; resource++) {
			if(matrix[resource][day] == -1) {
				solution.getRoutes().add(route);
				int routeIndex = solution.getRoutes().size() - 1;
				matrix[resource][day] = routeIndex;
				solution.getRoutesByDay(day).add(routeIndex);
				return routeIndex;
			}
		}
		return -1;
	}
	
	private boolean hasFreeSlot(Solution solution, int day) {
		for(int[] row : solution.getResourceDayRoute())
			if(row[day] == -1) return true;
		return false;
	}
	
	// Cost (travel + waiting) of the cheapest feasible append of one of the tasks, or Integer.MAX_VALUE
	private int bestAppendCost(Route route, ArrayList<Integer> tasks, int minStart) {
		int task = bestAppendTask(route, tasks, minStart);
		if(task < 0) return Integer.MAX_VALUE;
		Task data = getTaskOrCallback(task);
		int lastLocation = getTaskOrCallback(route.getRouteTasks().get(route.getRouteTasks().size() - 1)).getLocation();
		int trav = instance.getTravTime(lastLocation, data.getLocation());
		return Math.max(route.getLastEndTime() + trav, minStart + trav) - route.getLastEndTime();
	}
	
	private int bestAppendTask(Route route, ArrayList<Integer> tasks, int minStart) {
		int lastLocation = getTaskOrCallback(route.getRouteTasks().get(route.getRouteTasks().size() - 1)).getLocation();
		int bestTask = -1, bestCost = Integer.MAX_VALUE;
		for(Integer task : tasks) {
			Task data = getTaskOrCallback(task);
			int trav = instance.getTravTime(lastLocation, data.getLocation());
			int start = Math.max(route.getLastEndTime() + trav, minStart + trav);
			if(start + data.getDuration() <= route.getCapacityTime() && start - route.getLastEndTime() < bestCost) {
				bestCost = start - route.getLastEndTime();
				bestTask = task;
			}
		}
		return bestTask;
	}
	
	// Appends as many tasks as possible to the end of the route. A task cannot start before minStart;
	// any gap is added as waiting time. At each step the cheapest (travel + waiting) feasible task is chosen.
	private int appendTasks(Route route, ArrayList<Integer> tasks, int minStart) {
		int moved = 0;
		while(!tasks.isEmpty()) {
			int lastLocation = getTaskOrCallback(route.getRouteTasks().get(route.getRouteTasks().size() - 1)).getLocation();
			int bestTask = -1, bestCost = Integer.MAX_VALUE;
			for(Integer task : tasks) {
				Task data = getTaskOrCallback(task);
				int trav = instance.getTravTime(lastLocation, data.getLocation());
				int start = Math.max(route.getLastEndTime() + trav, minStart + trav);
				if(start + data.getDuration() <= route.getCapacityTime() && start - route.getLastEndTime() < bestCost) {
					bestCost = start - route.getLastEndTime();
					bestTask = task;
				}
			}
			if(bestTask < 0) break;
			Task data = getTaskOrCallback(bestTask);
			int trav = instance.getTravTime(lastLocation, data.getLocation());
			int start = Math.max(route.getLastEndTime() + trav, minStart + trav);
			route.addTask(bestTask, instance.getDistance(lastLocation, data.getLocation()), trav,
					start - route.getLastEndTime() - trav, data.getDuration());
			tasks.remove((Integer) bestTask);
			moved++;
		}
		return moved;
	}
	
	// Reschedules the displaced tasks: same FSE on subsequent days, other FSEs on the same day (after time t)
	// or on subsequent days, and finally new routes on the earliest future days with a free FSE.
	public void rescheduleDisplaced(Solution solution, ArrayList<Integer> tasks, int dayEvent, int t, int selectedRoute) {
		int[][] matrix = solution.getResourceDayRoute();
		int days = matrix[0].length;
		
		ArrayList<Integer> callbacks = new ArrayList<Integer>();
		for(Integer task : tasks) {
			if(instance.getCollaborations().containsKey(task))
				System.err.println("Error: collaborative task " + task + " must not be displaced.");
			if(instance.getCallbacks().containsKey(task)) callbacks.add(task);
		}
		
		int resource = -1;
		for(int r = 0; r < matrix.length; r++)
			if(matrix[r][dayEvent] == selectedRoute) resource = r;
		
		// 1. Same FSE, subsequent days
		for(int day = dayEvent + 1; day < days && !tasks.isEmpty() && resource >= 0; day++) {
			int routeIndex = matrix[resource][day];
			if(routeIndex < 0 || solution.getRoutes().get(routeIndex).getRouteTasks().isEmpty()) continue;
			if(appendTasks(solution.getRoutes().get(routeIndex), tasks, 0) > 0)
				System.out.println("  Displaced tasks appended to route " + routeIndex + " (same FSE, day " + day + ")");
		}
		
		// 2. Other FSEs, same day or subsequent days. On each day the cheapest (travel + waiting) append over
		// all routes of the day is chosen first, so FSEs that have been idle since before t are used last.
		for(int day = dayEvent; day < days && !tasks.isEmpty(); day++) {
			boolean appended = true;
			while(appended && !tasks.isEmpty()) {
				appended = false;
				int bestRoute = -1, bestCost = Integer.MAX_VALUE;
				for(Integer routeIndex : solution.getRoutesByDay(day)) {
					if(routeIndex == selectedRoute) continue;
					if(resource >= 0 && matrix[resource][day] == routeIndex) continue;
					Route route = solution.getRoutes().get(routeIndex);
					if(route.getRouteTasks().isEmpty()) continue;
					int cost = bestAppendCost(route, tasks, day == dayEvent ? t : 0);
					if(cost < bestCost || (cost == bestCost && routeIndex < bestRoute)) {
						bestCost = cost;
						bestRoute = routeIndex;
					}
				}
				if(bestRoute >= 0 && bestCost < Integer.MAX_VALUE) {
					ArrayList<Integer> single = new ArrayList<Integer>();
					Route route = solution.getRoutes().get(bestRoute);
					int chosen = bestAppendTask(route, tasks, day == dayEvent ? t : 0);
					single.add(chosen);
					tasks.remove((Integer) chosen);
					appendTasks(route, single, day == dayEvent ? t : 0);
					System.out.println("  Displaced task " + chosen + " appended to route " + bestRoute + " (other FSE, day " + day + ")");
					appended = true;
				}
			}
		}
		
		// 3. New routes on the earliest future days
		int day = dayEvent + 1;
		while(!tasks.isEmpty() && day < days) {
			if(!hasFreeSlot(solution, day)) {
				day++;
				continue;
			}
			Route route = new Route(instance.getShiftDuration());
			int first = tasks.remove(0);
			route.addTask(first, 0, 0, 0, getTaskOrCallback(first).getDuration());
			appendTasks(route, tasks, 0);
			int routeIndex = registerRoute(solution, route, day);
			displacedRoutesCreated++;
			System.out.println("  New route " + routeIndex + " created on day " + day + " for displaced tasks");
		}
		
		// 4. Last resort (no future day left): new routes on the day of the callback, starting at time t
		while(!tasks.isEmpty() && hasFreeSlot(solution, dayEvent)
				&& t + getTaskOrCallback(tasks.get(0)).getDuration() <= instance.getShiftDuration()) {
			Route route = new Route(instance.getShiftDuration());
			route.setStartOffset(t);
			int first = tasks.remove(0);
			route.addTask(first, 0, 0, 0, getTaskOrCallback(first).getDuration());
			appendTasks(route, tasks, t);
			int routeIndex = registerRoute(solution, route, dayEvent);
			displacedRoutesCreated++;
			System.out.println("  New route " + routeIndex + " created on day " + dayEvent + " (last resort) for displaced tasks");
		}
		
		if(!tasks.isEmpty()) System.err.println("Error: displaced tasks could not be scheduled within the horizon: " + tasks);
		
		// Pending medium priority callbacks displaced by a high priority callback served with overtime may move to a
		// later day: they count as deferred and are handled from the start of that day
		for(Integer callback : callbacks) {
			int[] call = callTimes.get(callback);
			int newDay = dayOf(solution, callback);
			if(call == null || newDay <= call[0]) continue;
			System.out.println("  Callback " + callback + " displaced to day " + newDay);
			if(call[0] == instance.getCallback(callback).getTimeEvent() / 1440) displacedCallbacksDeferred++;
			callTimes.put(callback, new int[] { newDay, 0 });
		}
	}
	
	// Day of the route that holds the task (-1 if none)
	private int dayOf(Solution solution, int task) {
		int[][] matrix = solution.getResourceDayRoute();
		for(int i = 0; i < matrix.length; i++)
			for(int j = 0; j < matrix[i].length; j++)
				if(matrix[i][j] >= 0 && solution.getRoutes().get(matrix[i][j]).getRouteTasks().contains(task)) return j;
		return -1;
	}

	// Helper method to get a task whether it's a regular task or callback
	private Task getTaskOrCallback(int taskId) {
		if(instance.getTasks().containsKey(taskId)) {
			return instance.getTask(taskId);
		} else if(instance.getCallbacks().containsKey(taskId)) {
			return instance.getCallback(taskId);
		} else if(instance.getDummies().containsKey(taskId)) {
			return instance.getDummy(taskId);
		}
		System.err.println("Task/Callback " + taskId + " not found!");
		return null;
	}
	
	public ArrayList<Integer> insertAfter(Solution solution, int selectedRoute, int currentTask, Task callback) {
		ArrayList<Integer> tasksToSchedule;
		
		Route route = solution.getRoutes().get(selectedRoute);
		
		int indexInRoute = route.getRouteTasks().indexOf(currentTask);
		int currentLocation = instance.getTask(currentTask).getLocation();
		
		int distance = instance.getDistance(currentLocation, callback.getLocation());
		int travTime = instance.getTravTime(currentLocation, callback.getLocation());
		route.getRouteTasks().add(indexInRoute+1, callback.getTaskID());
		route.getStartTimes().add(indexInRoute+1, route.getEndTimes().get(indexInRoute) + travTime);
		route.getEndTimes().add(indexInRoute+1, route.getStartTimes().get(indexInRoute+1) + callback.getDuration());
		route.setValuesToPosition(indexInRoute+1, instance);
		
		ArrayList<Integer> tempRoute = new ArrayList<Integer>(route.getRouteTasks().subList(0, indexInRoute + 1));
		
		tasksToSchedule = new ArrayList<Integer>(route.getRouteTasks().subList(indexInRoute+2, route.getRouteTasks().size()));
		
		route.getRouteTasks().clear();
		route.getStartTimes().clear();
		route.getEndTimes().clear();
		
		route.addTask(tempRoute.get(0), 0, 0, 0, instance.getTask(tempRoute.get(0)).getDuration());
		for(int j = 1; j < tempRoute.size(); j++) {
			int dist = instance.getDistance(instance.getTask(tempRoute.get(j-1)).getLocation(), instance.getTask(tempRoute.get(j)).getLocation());
			int trav = instance.getTravTime(instance.getTask(tempRoute.get(j-1)).getLocation(), instance.getTask(tempRoute.get(j)).getLocation());
			route.addTask(tempRoute.get(j), dist, trav, 0, instance.getTask(tempRoute.get(j)).getDuration());
		}
		
		for(Integer task : tasksToSchedule) {
			if(instance.getCallbacks().containsKey(task)) {
				route.addTask(task, 
						instance.getDistance(callback.getLocation(), instance.getCallback(task).getLocation()), 
						instance.getTravTime(callback.getLocation(), instance.getCallback(task).getLocation()), 
						0, instance.getCallback(task).getDuration());
				tasksToSchedule.remove((Integer) task);
			}
		}
		
//		for(Integer taskToRemove : tasksToSchedule) {
//			if(!instance.getCallbacks().containsKey(taskToRemove)) {
//				int i = route.getRouteTasks().indexOf(taskToRemove);
//				route.getRouteTasks().remove(i);
//				route.getStartTimes().remove(i);
//				route.getEndTimes().remove(i);
//			} else {
//				Task formerCallback = instance.getCallback((Integer) taskToRemove);
//				int i = route.getRouteTasks().indexOf(taskToRemove);
//				route.getRouteTasks().remove(i);
//				route.getStartTimes().remove(i);
//				route.getEndTimes().remove(i);
//				
//				route.addTask(formerCallback.getTaskID(), 
//						instance.getDistance(callback.getLocation(), formerCallback.getLocation()), 
//						instance.getTravTime(callback.getLocation(), formerCallback.getLocation()), 
//						0, formerCallback.getDuration());
//				tasksToSchedule.remove((Integer) taskToRemove);
//			}
//		}
		
		completeRouteForwardCallback(route, tasksToSchedule, callback.getLocation());
		
		return tasksToSchedule;
	}

	private void mappingResourcesToRoutes(Solution solution, ArrayList<Resource> resources) {
		Hashtable<Integer,ArrayList<Integer>> resourcesByShift = instance.getResourcesByShift();
		Hashtable<Integer, ArrayList<Integer>> routesByDay = solution.getRoutesByDay();
		
		for(int i = 0; i < instance.getResources().get(0).getStartShift().length; i++)
			routesByDay.put(i, new ArrayList<Integer>());
		
		int[][] assignmentMatrix = new int[instance.getResources().size()][instance.getResources().get(0).getStartShift().length];
		for(int i = 0; i < assignmentMatrix.length; i++)
			for(int j = 0; j < assignmentMatrix[0].length; j++)
				assignmentMatrix[i][j] = -1;
		
		ArrayList<Integer> routesToAssign = new ArrayList<Integer>();
		for(int i = 0; i < solution.getNumberRoutes(); i++)
			routesToAssign.add(i);
		
		ArrayList<Integer> indexes = new ArrayList<Integer>();
		for(int j = 0; j < resourcesByShift.get(1).size(); j++)
			for(int i = 0; i < resourcesByShift.size(); i++)
				indexes.add(resourcesByShift.get(i+1).get(j) - 1);
		
		while(!routesToAssign.isEmpty()) {
			int routeIndex = routesToAssign.get(0);
			boolean assigned = false;
			
			for(Integer i : indexes) {
//			for(int i = 0; i < assignmentMatrix.length; i++) {
				for(int j = 0; j < assignmentMatrix[0].length; j++) {

					if(assignmentMatrix[i][j] == -1) {
						assignmentMatrix[i][j] = routeIndex;
						routesToAssign.remove((Integer) routeIndex);
						if(solution.getRoutes().get(routeIndex).isCollaborative()) {
							ArrayList<Integer> relatedRoutes = new ArrayList<Integer>();
							for(int k = 0; k < routesToAssign.size(); k++) {
								if(solution.getRoutes().get(routeIndex).isRelated(instance, solution.getRoutes().get(routesToAssign.get(k)))) {
									relatedRoutes.add(routesToAssign.get(k));
								}
							}
							
							for(int t = 0; t < relatedRoutes.size(); t++) {
								for(int k = 0; k < routesToAssign.size(); k++) {
									if(solution.getRoutes().get(relatedRoutes.get(t)).isRelated(instance, solution.getRoutes().get(routesToAssign.get(k))) 
											&& !relatedRoutes.contains(routesToAssign.get(k))) {
										relatedRoutes.add(routesToAssign.get(k));
									}
								}
							}
							
							int auxi = 1;
							for(Integer relRouteIndex : relatedRoutes) {
									assignmentMatrix[i+auxi][j] = relRouteIndex;
									routesToAssign.remove((Integer) relRouteIndex);
									auxi++;
							}							
						}

						assigned = true;
						break;
					}
				}
				if(assigned) break;
			}
		}
		
		solution.setResourceDayRoute(assignmentMatrix);
		
		for(int j = 0; j < assignmentMatrix[0].length; j++) {
			for(int i = 0; i < assignmentMatrix.length; i++) {
				if(assignmentMatrix[i][j] != -1) routesByDay.get(j).add(assignmentMatrix[i][j]);
			}
		}
			
	}

	private void init() {
		calcNearestDist();
		calcNearestTimeFrom();
		calcNearestTimeTo();
		sortTasksByLocation();
		sortTasksByDuration();
		sortLocationsByDemand();
	}

	private void calcNearestDist() {
		int index = 0;
		int lb = 0;
		int ub = Integer.MAX_VALUE;
		ArrayList<Integer> assigned = new ArrayList<Integer>();

		for (int i = 0; i < numLocations; i++) {
			int[] row = instance.getRowDistMatrix(i);
			for (int t = 0; t < numLocations - 1; t++) {
				for (int j = 0; j < numLocations; j++) {
					if (row[j] < ub && row[j] >= lb && j != i && !assigned.contains(j)) {
						ub = row[j];
						index = j;
					}
				}
				lb = row[index];
				ub = Integer.MAX_VALUE;
				nearestDist[i][t] = index;
				assigned.add(index);
			}

			lb = 0;
			ub = Integer.MAX_VALUE;
			assigned.clear();
		}

	}

	private void calcNearestTimeFrom() {
		int index = 0;
		int lb = 0;
		int ub = Integer.MAX_VALUE;
		ArrayList<Integer> assigned = new ArrayList<Integer>();

		for (int i = 0; i < numLocations; i++) {
			int[] row = instance.getRowTimeMatrix(i);
			for (int t = 0; t < numLocations - 1; t++) {
				for (int j = 0; j < numLocations; j++) {
					if (row[j] < ub && row[j] >= lb && j != i && !assigned.contains(j)) {
						ub = row[j];
						index = j;
					}
				}
				lb = row[index];
				ub = Integer.MAX_VALUE;
				nearestTimeFrom[i][t] = index;
				assigned.add(index);
			}

			lb = 0;
			ub = Integer.MAX_VALUE;
			assigned.clear();
		}

	}

	private void calcNearestTimeTo() {
		int index = 0;
		int lb = 0;
		int ub = Integer.MAX_VALUE;
		ArrayList<Integer> assigned = new ArrayList<Integer>();

		for (int j = 0; j < numLocations; j++) {
			int[] column = instance.getColTimeMatrix(j);
			for (int t = 0; t < numLocations - 1; t++) {
				for (int i = 0; i < numLocations; i++) {
					if (column[i] < ub && column[i] >= lb && i != j && !assigned.contains(i)) {
						ub = column[i];
						index = i;
					}
				}
				lb = column[index];
				ub = Integer.MAX_VALUE;
				nearestTimeTo[j][t] = index;
				assigned.add(index);
			}

			lb = 0;
			ub = Integer.MAX_VALUE;
			assigned.clear();
		}

	}

	private void sortTasksByLocation() {
		for (int i = 0; i < numLocations; i++) {
			ArrayList<Integer> tasksList = new ArrayList<Integer>();
			for (int j = 1; j <= instance.getTasks().size(); j++)
				if (instance.getTask(j).getLocation() == i)
					tasksList.add(j);
			tasksByLocation.put(i, tasksList);
		}

	}

	private void sortTasksByDuration() {
		ArrayList<Task> tasks = new ArrayList<Task>();
		for (int i = 1; i <= instance.getTasks().size(); i++)
			tasks.add(instance.getTask(i));

		Collections.sort(tasks);

		for (Task task : tasks)
			tasksByDuration.add(task.getTaskID());

	}

	private void sortLocationsByDemand() {
		ArrayList<Integer> indexes = new ArrayList<Integer>();
		int minSize = 0;
		int indexMin = 0;
		for (int i = 0; i < numLocations; i++) {
			if (tasksByLocation.get(i).size() <= minSize) {
				indexMin = i;
			}
		}

		for (int i = 0; i < numLocations; i++) {
			int maxindex = indexMin;
			for (int j = 0; j < numLocations; j++) {
				if (tasksByLocation.get(j).size() >= tasksByLocation.get(maxindex).size() && !indexes.contains(j)) {
					maxindex = j;
				}
			}
			locationsByDemand[i] = maxindex;
			indexes.add(maxindex);
		}
	}

	public ArrayList<Integer> getFeasibleTasks(int currentLocation, int consumedTime, int availability) {
		ArrayList<Integer> feasibleJobs = new ArrayList<Integer>();

		int[] rankedLocations = nearestTimeFrom[currentLocation];
		for (int i = 0; i < rankedLocations.length; i++) {
			ArrayList<Integer> candidateTasks = tasksByLocation.get(rankedLocations[i]);
			for (int j = 0; j < candidateTasks.size(); j++) {
				if (consumedTime + instance.getTravTime(currentLocation, rankedLocations[i])
						+ instance.getTask(candidateTasks.get(j)).getDuration() <= availability) {
					feasibleJobs.add(candidateTasks.get(j));
				}
			}
		}

		return feasibleJobs;
	}

	public ArrayList<Integer> getFeasibleTasksToSchedule(ArrayList<Integer> tasksToSchedule, int currentLocation,
			int consumedTime, int availability) {
		ArrayList<Integer> feasibleJobs = new ArrayList<Integer>();

		int[] rankedLocations = nearestTimeFrom[currentLocation];
		for (int i = 0; i < rankedLocations.length; i++) {
			ArrayList<Integer> candidateTasks = tasksByLocation.get(rankedLocations[i]);
			for (int j = 0; j < candidateTasks.size(); j++) {
				if (consumedTime + instance.getTravTime(currentLocation, rankedLocations[i])
						+ getTaskOrCallback(candidateTasks.get(j)).getDuration() <= availability
						&& tasksToSchedule.contains(candidateTasks.get(j))) {
					feasibleJobs.add(candidateTasks.get(j));
				}
			}
		}

		return feasibleJobs;
	}

	public ArrayList<Integer> getFeasiblePreviousTasks(ArrayList<Integer> tasksToSchedule, int currentLocation,
			int endColTime, int durationCol) {
		int availability = endColTime - durationCol;
		ArrayList<Integer> feasibleJobs = new ArrayList<Integer>();

		int[] rankedLocations = nearestTimeTo[currentLocation];
		for (int i = 0; i < rankedLocations.length; i++) {
			ArrayList<Integer> candidateTasks = tasksByLocation.get(rankedLocations[i]);
			for (int j = 0; j < candidateTasks.size(); j++) {
				if (instance.getTravTime(rankedLocations[i], currentLocation)
						+ instance.getTask(candidateTasks.get(j)).getDuration() <= availability
						&& tasksToSchedule.contains(candidateTasks.get(j))) {
					feasibleJobs.add(candidateTasks.get(j));
				}
			}
		}

		return feasibleJobs;
	}
}
