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
	
	public int getDeferredCallbacks() {
		return deferredCallbacks;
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

		for (Task callback : callbacks) {
			int timeEvent = callback.getTimeEvent();
			int dayEvent = timeEvent / 1440;
			int t = timeEvent % 1440;
			
			// Callbacks that arrive after the shift ends (or that cannot finish within the shift of
			// the day they occur) are deferred to the beginning of the next day.
			if(t >= shift || t + callback.getDuration() > shift) {
				System.out.println("Callback " + callback.getTaskID() + " (day " + dayEvent + ", t = " + t
						+ ", duration " + callback.getDuration() + ") cannot be served within the shift: deferred to day " + (dayEvent + 1));
				deferredCallbacks++;
				dayEvent++;
				t = 0;
			}
			
			if(dayEvent >= days) {
				System.err.println("Error: callback " + callback.getTaskID() + " is beyond the planning horizon (day " + dayEvent + ").");
				continue;
			}
			
			System.out.println(callback.getTaskID() + " - Day: " + dayEvent + " - t: " + t);

			ArrayList<Integer> tasksToSchedule = insertion.scheduleCallback(solution, callback, dayEvent, t);
			int selectedRoute = insertion.getLastSelectedRoute();

			// Handle displaced tasks that couldn't fit in the same route
			if(!tasksToSchedule.isEmpty()) {
				System.out.println("Handling " + tasksToSchedule.size() + " displaced tasks...");
				insertion.rescheduleDisplaced(solution, tasksToSchedule, dayEvent, t, selectedRoute);
			}
		}
	}

}
