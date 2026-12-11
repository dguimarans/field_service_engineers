package simulation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

import problem.Instance;
import problem.Task;
import solver.Insertion;
import solver.Solution;

public class Simulation {

	private Instance instance;
	private Solution solution;
	private Insertion insertion;
	
	private int deferredCallbacks = 0;

	public Simulation(Instance instance, Solution solution) {
		this.instance = instance;
		this.solution = solution;
		this.insertion = new Insertion(instance);
	}
	
	public Insertion getInsertion() {
		return insertion;
	}
	
	// Callbacks deferred statically or dynamically, and pending callbacks displaced to a later day
	public int getDeferredCallbacks() {
		return deferredCallbacks + insertion.getDisplacedCallbacksDeferred();
	}
	
	public int getCallbackRoutesCreated() {
		return insertion.getCallbackRoutesCreated();
	}
	
	public int getDisplacedRoutesCreated() {
		return insertion.getDisplacedRoutesCreated();
	}

	public void run() {
		ArrayList<Task> callbacks = new ArrayList<Task>(instance.getCallbacks().values());
		Collections.sort(callbacks, new Comparator<Task>() {
			public int compare(Task a, Task b) {
				if(a.getTimeEvent() != b.getTimeEvent()) return Integer.compare(a.getTimeEvent(), b.getTimeEvent());
				return Integer.compare(a.getTaskID(), b.getTaskID());
			}
		});
		
		int shift = instance.getShiftDuration();
		int days = solution.getResourceDayRoute()[0].length;

		ArrayList<Integer> scheduledWithPartner = new ArrayList<Integer>();
		
		for (Task callback : callbacks) {
			if(scheduledWithPartner.contains(callback.getTaskID())) continue;
			
			// A callback with a partner callback is scheduled together with it
			Task partner = null;
			if(instance.isCollaboration(callback.getTaskID()) && instance.getCallbacks().containsKey(instance.getCollabPair(callback.getTaskID())))
				partner = instance.getCallback(instance.getCollabPair(callback.getTaskID()));
			
			int timeEvent = callback.getTimeEvent();
			int dayEvent = timeEvent / 1440;
			int t = timeEvent % 1440;
			
			boolean deferred = false;
			boolean scheduled = false;
			ArrayList<Integer> tasksToSchedule = null;
			
			// A callback (or a pair of collaborative callbacks) is deferred to the beginning of the next day if it
			// arrives after the shift ends, cannot finish within the shift of the day it occurs, or if no FSE
			// (nor a free one) can serve it that day.
			// High priority callbacks are never deferred: they are served on their day, with overtime if needed.
			boolean high = partner == null && callback.getPriority() == 3;
			while(true) {
				if(!high && (t >= shift || t + callback.getDuration() > shift || (partner != null && t + partner.getDuration() > shift))) {
					System.out.println("Callback " + callback.getTaskID() + " (day " + dayEvent + ", t = " + t
							+ ", duration " + callback.getDuration() + ") cannot be served within the shift: deferred to day " + (dayEvent + 1));
					if(!deferred) deferredCallbacks += partner == null ? 1 : 2;
					deferred = true;
					dayEvent++;
					t = 0;
				}
				
				if(dayEvent >= days) {
					System.err.println("Error: callback " + callback.getTaskID() + " is beyond the planning horizon (day " + dayEvent + ").");
					break;
				}
				
				System.out.println(callback.getTaskID() + " - Day: " + dayEvent + " - t: " + t);
				
				if(partner != null) {
					scheduled = insertion.scheduleCollaborativeCallbacks(solution, callback, partner, dayEvent, t);
				} else {
					tasksToSchedule = insertion.scheduleCallback(solution, callback, dayEvent, t);
					scheduled = tasksToSchedule != null;
				}
				if(scheduled) break;
				
				System.out.println("Callback " + callback.getTaskID() + " cannot be served on day " + dayEvent + ": deferred to day " + (dayEvent + 1));
				if(!deferred) deferredCallbacks += partner == null ? 1 : 2;
				deferred = true;
				dayEvent++;
				t = 0;
			}
			if(partner != null) {
				scheduledWithPartner.add(partner.getTaskID());
				continue;
			}
			if(!scheduled) continue;
			int selectedRoute = insertion.getLastSelectedRoute();

			// Handle displaced tasks that couldn't fit in the same route
			if(!tasksToSchedule.isEmpty()) {
				System.out.println("Handling " + tasksToSchedule.size() + " displaced tasks...");
				insertion.rescheduleDisplaced(solution, tasksToSchedule, dayEvent, t, selectedRoute);
			}
		}
	}

}
