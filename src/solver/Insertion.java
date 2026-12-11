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
	
	private void completeRouteBackwardsCallback(Route supportRoute, ArrayList<Integer> tasksToSchedule, int supportTask,
			int endTime) {
		ArrayList<Integer> previousTasks = new ArrayList<Integer>();
		ArrayList<Integer> localTasksToSchedule = new ArrayList<Integer>(tasksToSchedule);

		previousTasks.add(supportTask);
		localTasksToSchedule.remove((Integer) supportTask);
		
		Task supportTaskData = new Task();
		if(instance.getTasks().containsKey(supportTask)) supportTaskData = instance.getTask(supportTask);
		else if(instance.getCallbacks().containsKey(supportTask)) supportTaskData = instance.getCallback(supportTask);
		else System.err.println("Task " + supportTask + " not found.");

		int currentPosition = supportTaskData.getLocation();
		int duration = supportTaskData.getDuration();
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
			
			Task taskData = new Task();
			if(instance.getTasks().containsKey(task)) taskData = instance.getTask(task);
			else if(instance.getCallbacks().containsKey(task)) taskData = instance.getCallback(task);
			else System.err.println("Task " + task + " not found.");

			int travTime = instance.getTravTime(taskData.getLocation(), currentPosition);
			endPrevTime = endPrevTime - duration - travTime;
			duration = taskData.getDuration();
			currentPosition = taskData.getLocation();

			previousTasks.add(task);
			localTasksToSchedule.remove((Integer) task);

			feasibleTasks = getFeasiblePreviousTasks(localTasksToSchedule, currentPosition, endPrevTime, duration);
		}

		int distance = 0;
		int travTime = 0;
		int waitTime = 0;
		if (previousTasks.size() > 1) {
			if(instance.getTasks().containsKey(previousTasks.get(previousTasks.size() - 1))) {
				supportRoute.addTask(previousTasks.get(previousTasks.size() - 1), 0, 0, 0,
						instance.getTask(previousTasks.get(previousTasks.size() - 1)).getDuration());
				tasksToSchedule.remove(previousTasks.get(previousTasks.size() - 1));
			} else if(instance.getCallbacks().containsKey(previousTasks.get(previousTasks.size() - 1))) {
				supportRoute.addTask(previousTasks.get(previousTasks.size() - 1), 0, 0, 0,
						instance.getCallback(previousTasks.get(previousTasks.size() - 1)).getDuration());
				tasksToSchedule.remove(previousTasks.get(previousTasks.size() - 1));
			}
			for (int i = previousTasks.size() - 2; i > 0; i--) {
				if(instance.getTasks().containsKey(previousTasks.get(previousTasks.get(i)))) {
					if(instance.getTasks().containsKey(previousTasks.get(i + 1))) {
						distance = instance.getDistance(instance.getTask(previousTasks.get(i + 1)).getLocation(),
								instance.getTask(previousTasks.get(i)).getLocation());
						travTime = instance.getTravTime(instance.getTask(previousTasks.get(i + 1)).getLocation(),
								instance.getTask(previousTasks.get(i)).getLocation());
						supportRoute.addTask(previousTasks.get(i), distance, travTime, 0,
								instance.getTask(previousTasks.get(i)).getDuration());
						tasksToSchedule.remove(previousTasks.get(i));
					} else if(instance.getCallbacks().containsKey(previousTasks.get(i + 1))) {
						distance = instance.getDistance(instance.getCallback(previousTasks.get(i + 1)).getLocation(),
								instance.getTask(previousTasks.get(i)).getLocation());
						travTime = instance.getTravTime(instance.getCallback(previousTasks.get(i + 1)).getLocation(),
								instance.getTask(previousTasks.get(i)).getLocation());
						supportRoute.addTask(previousTasks.get(i), distance, travTime, 0,
								instance.getTask(previousTasks.get(i)).getDuration());
						tasksToSchedule.remove(previousTasks.get(i));
					}
				} else if(instance.getCallbacks().containsKey(previousTasks.get(previousTasks.get(i)))) {
					if(instance.getTasks().containsKey(previousTasks.get(i + 1))) {
						distance = instance.getDistance(instance.getTask(previousTasks.get(i + 1)).getLocation(),
							instance.getCallback(previousTasks.get(i)).getLocation());
						travTime = instance.getTravTime(instance.getTask(previousTasks.get(i + 1)).getLocation(),
							instance.getCallback(previousTasks.get(i)).getLocation());
						supportRoute.addTask(previousTasks.get(i), distance, travTime, 0,
							instance.getCallback(previousTasks.get(i)).getDuration());
						tasksToSchedule.remove(previousTasks.get(i));
					} else if(instance.getCallbacks().containsKey(previousTasks.get(i + 1))) {
						distance = instance.getDistance(instance.getCallback(previousTasks.get(i + 1)).getLocation(),
								instance.getCallback(previousTasks.get(i)).getLocation());
						travTime = instance.getTravTime(instance.getCallback(previousTasks.get(i + 1)).getLocation(),
								instance.getCallback(previousTasks.get(i)).getLocation());
						supportRoute.addTask(previousTasks.get(i), distance, travTime, 0,
								instance.getCallback(previousTasks.get(i)).getDuration());
						tasksToSchedule.remove(previousTasks.get(i));
					}
				}
			}
			if(instance.getTasks().containsKey(previousTasks.get(1))) {
				distance = instance.getDistance(instance.getTask(previousTasks.get(1)).getLocation(),
					supportTaskData.getLocation());
				travTime = instance.getTravTime(instance.getTask(previousTasks.get(1)).getLocation(),
					supportTaskData.getLocation());
				waitTime = endTime - supportTaskData.getDuration() - supportRoute.getLastEndTime() - travTime;
			} else if(instance.getCallbacks().containsKey(previousTasks.get(1))) {
				distance = instance.getDistance(instance.getCallback(previousTasks.get(1)).getLocation(),
						supportTaskData.getLocation());
					travTime = instance.getTravTime(instance.getCallback(previousTasks.get(1)).getLocation(),
						supportTaskData.getLocation());
					waitTime = endTime - supportTaskData.getDuration() - supportRoute.getLastEndTime() - travTime;
			}
		} else {
			waitTime = endTime - supportTaskData.getDuration();
		}

		supportRoute.addTask(supportTask, distance, travTime, waitTime, supportTaskData.getDuration());
		tasksToSchedule.remove((Integer) supportTask);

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
					&& route.getLastEndTime() + instance.getTravTime(currentPosition, currentPosition) + instance.getTask(task).getDuration() <= route.getCapacityTime())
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
		Route route;
		int travelFromCurrent;
		ArrayList<Integer> displaced;
		boolean feasible;
	}

	// Schedules a callback that occurs on working day dayEvent at local time t (minutes since shift start).
	// Returns the planned tasks that were displaced and could not be rescheduled in the same route,
	// or null if the callback cannot be served on that day.
	public ArrayList<Integer> scheduleCallback(Solution solution, Task callback, int dayEvent, int t) {
		ArrayList<Integer> affectedRoutes = solution.getRoutesByDay(dayEvent);

		Candidate best = null;
		for(Integer routeIndex : affectedRoutes) {
			Route old = solution.getRoutes().get(routeIndex);
			if(old.getRouteTasks().isEmpty()) continue;
			Candidate cand = buildCandidate(old, routeIndex, callback, t);
			if(!cand.feasible) continue;
			if(best == null || cand.travelFromCurrent < best.travelFromCurrent
					|| (cand.travelFromCurrent == best.travelFromCurrent && cand.routeIndex < best.routeIndex))
				best = cand;
		}

		ArrayList<Integer> tasksToSchedule = new ArrayList<Integer>();

		if(best != null) {
			tasksToSchedule = best.displaced;
			Route route = fillGaps(best.route, tasksToSchedule, callback.getTaskID());
			solution.getRoutes().set(best.routeIndex, route);
			this.lastSelectedRoute = best.routeIndex;
			int lastTaskIndex = route.getRouteTasks().get(route.getRouteTasks().size() - 1);
			completeRouteForwardCallback(route, tasksToSchedule, getTaskOrCallback(lastTaskIndex).getLocation());
			if(!tasksToSchedule.isEmpty()) System.out.println("Displaced tasks remaining: " + tasksToSchedule);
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
	
	private Candidate buildCandidate(Route old, int routeIndex, Task callback, int t) {
		Candidate cand = new Candidate();
		cand.routeIndex = routeIndex;
		cand.displaced = new ArrayList<Integer>();
		
		ArrayList<Integer> tasks = old.getRouteTasks();
		
		// Current task: last task started by time t (the first task if none has started yet)
		int current = 0;
		for(int i = 0; i < tasks.size(); i++)
			if(old.getStartTimes().get(i) <= t) current = i;
		
		// Items after the current task: callbacks and collaborative tasks are kept (collaborative tasks are
		// pinned to their original start), the other planned tasks are displaced
		ArrayList<Integer> kept = new ArrayList<Integer>();
		int firstPosition = 0;
		for(int i = current + 1; i < tasks.size(); i++) {
			if(instance.getCallbacks().containsKey(tasks.get(i))) {
				kept.add(i);
				firstPosition = kept.size();
			} else if(instance.getCollaborations().containsKey(tasks.get(i))) {
				kept.add(i);
			} else cand.displaced.add(tasks.get(i));
		}
		
		cand.travelFromCurrent = instance.getTravTime(getTaskOrCallback(tasks.get(current)).getLocation(), callback.getLocation());
		cand.feasible = false;
		
		// The callback goes after the last kept callback, at the earliest position that keeps pinned tasks at their start
		for(int position = firstPosition; position <= kept.size(); position++) {
			Route route = tryBuild(old, current, kept, position, callback, t);
			if(route != null) {
				cand.route = route;
				cand.feasible = route.getLastEndTime() <= route.getCapacityTime();
				break;
			}
		}
		return cand;
	}
	
	// Fills the waiting gaps that precede pinned collaborative tasks placed after the new callback with displaced
	// tasks (nearest first, same location included), as long as the pinned task still starts at its start time.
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
				// gap before a pinned task
				int pinnedStart = old.getStartTimes().get(k);
				while(true) {
					int bestTask = -1, bestTravel = Integer.MAX_VALUE;
					for(Integer candidate : displaced) {
						Task data = instance.getTask(candidate);
						int trav = instance.getTravTime(lastLocation, data.getLocation());
						int end = route.getLastEndTime() + trav + data.getDuration();
						if(end + instance.getTravTime(data.getLocation(), task.getLocation()) <= pinnedStart && trav < bestTravel) {
							bestTravel = trav;
							bestTask = candidate;
						}
					}
					if(bestTask < 0) break;
					Task data = instance.getTask(bestTask);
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
			route.addTask(tasks.get(k), distance, travTime, old.getStartTimes().get(k) - arrival, task.getDuration());
			lastLocation = task.getLocation();
		}
		return route;
	}
	
	// Builds the route: prefix up to the current task, kept items, with the new callback inserted before kept[position].
	// Returns null if a pinned collaborative task could not start at its original start time.
	private Route tryBuild(Route old, int current, ArrayList<Integer> kept, int position, Task callback, int t) {
		ArrayList<Integer> tasks = old.getRouteTasks();
		
		Route route = new Route(old.getCapacityTime());
		route.setCollaborative(old.isCollaborative());
		route.setStartOffset(old.getStartOffset());
		
		int lastLocation = -1;
		int total = current + 1 + kept.size() + 1;
		for(int k = 0; k < total; k++) {
			int id, originalStart;
			boolean pinned = false;
			if(k <= current) {
				id = tasks.get(k);
				originalStart = old.getStartTimes().get(k);
			} else if(k - current - 1 == position) {
				id = callback.getTaskID();
				originalStart = -1;
			} else {
				int keptIndex = k - current - 1 - (k - current - 1 > position ? 1 : 0);
				int i = kept.get(keptIndex);
				id = tasks.get(i);
				originalStart = old.getStartTimes().get(i);
				pinned = instance.getCollaborations().containsKey(id);
			}
			Task task = getTaskOrCallback(id);
			int distance = 0, travTime = 0;
			if(lastLocation >= 0) {
				distance = instance.getDistance(lastLocation, task.getLocation());
				travTime = instance.getTravTime(lastLocation, task.getLocation());
			}
			int arrival = route.getLastEndTime() + travTime;
			int start;
			if(originalStart < 0) start = Math.max(arrival, t + travTime); // the callback was unknown before t
			else {
				if(pinned && arrival > originalStart) return null;
				start = Math.max(arrival, originalStart);
			}
			route.addTask(id, distance, travTime, start - arrival, task.getDuration());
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
	
	// Appends as many tasks as possible to the end of the route. A task cannot start before minStart;
	// any gap is added as waiting time. At each step the cheapest (travel + waiting) feasible task is chosen.
	private int appendTasks(Route route, ArrayList<Integer> tasks, int minStart) {
		int moved = 0;
		while(!tasks.isEmpty()) {
			int lastLocation = getTaskOrCallback(route.getRouteTasks().get(route.getRouteTasks().size() - 1)).getLocation();
			int bestTask = -1, bestCost = Integer.MAX_VALUE;
			for(Integer task : tasks) {
				Task data = instance.getTask(task);
				int trav = instance.getTravTime(lastLocation, data.getLocation());
				int start = Math.max(route.getLastEndTime() + trav, minStart + trav);
				if(start + data.getDuration() <= route.getCapacityTime() && start - route.getLastEndTime() < bestCost) {
					bestCost = start - route.getLastEndTime();
					bestTask = task;
				}
			}
			if(bestTask < 0) break;
			Task data = instance.getTask(bestTask);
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
		
		for(Integer task : tasks)
			if(instance.getCollaborations().containsKey(task))
				System.err.println("Error: collaborative task " + task + " must not be displaced.");
		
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
		
		// 2. Other FSEs, same day or subsequent days
		for(int day = dayEvent; day < days && !tasks.isEmpty(); day++) {
			for(Integer routeIndex : new ArrayList<Integer>(solution.getRoutesByDay(day))) {
				if(tasks.isEmpty()) break;
				if(routeIndex == selectedRoute) continue;
				if(resource >= 0 && matrix[resource][day] == routeIndex) continue;
				Route route = solution.getRoutes().get(routeIndex);
				if(route.getRouteTasks().isEmpty()) continue;
				if(appendTasks(route, tasks, day == dayEvent ? t : 0) > 0)
					System.out.println("  Displaced tasks appended to route " + routeIndex + " (other FSE, day " + day + ")");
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
			route.addTask(first, 0, 0, 0, instance.getTask(first).getDuration());
			appendTasks(route, tasks, 0);
			int routeIndex = registerRoute(solution, route, day);
			displacedRoutesCreated++;
			System.out.println("  New route " + routeIndex + " created on day " + day + " for displaced tasks");
		}
		
		// 4. Last resort (no future day left): new routes on the day of the callback, starting at time t
		while(!tasks.isEmpty() && hasFreeSlot(solution, dayEvent)
				&& t + instance.getTask(tasks.get(0)).getDuration() <= instance.getShiftDuration()) {
			Route route = new Route(instance.getShiftDuration());
			route.setStartOffset(t);
			int first = tasks.remove(0);
			route.addTask(first, 0, 0, 0, instance.getTask(first).getDuration());
			appendTasks(route, tasks, t);
			int routeIndex = registerRoute(solution, route, dayEvent);
			displacedRoutesCreated++;
			System.out.println("  New route " + routeIndex + " created on day " + dayEvent + " (last resort) for displaced tasks");
		}
		
		if(!tasks.isEmpty()) System.err.println("Error: displaced tasks could not be scheduled within the horizon: " + tasks);
	}

	// Helper method to get a task whether it's a regular task or callback
	private Task getTaskOrCallback(int taskId) {
		if(instance.getTasks().containsKey(taskId)) {
			return instance.getTask(taskId);
		} else if(instance.getCallbacks().containsKey(taskId)) {
			return instance.getCallback(taskId);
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
						+ instance.getTask(candidateTasks.get(j)).getDuration() <= availability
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
