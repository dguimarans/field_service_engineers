package simulation;

import java.util.Hashtable;

import problem.Instance;
import problem.Task;
import solver.Route;
import solver.Solution;

public class CallbackStats {

	// Prints the suspensions, dummy jobs and the response time (callback start - local call time) by priority
	public static void print(Instance instance, Solution solution, Simulation simulation) {
		Hashtable<Integer, int[]> callTimes = simulation.getInsertion().getCallTimes();
		long[] sum = new long[4];
		int[] count = new int[4];
		int[] max = new int[4];
		
		for(Task callback : instance.getCallbacks().values()) {
			int[] call = callTimes.get(callback.getTaskID());
			if(call == null) continue;
			for(Route route : solution.getRoutes()) {
				int position = route.getRouteTasks().indexOf(callback.getTaskID());
				if(position < 0) continue;
				int response = route.getStartTimes().get(position) - call[1];
				int p = callback.getPriority();
				sum[p] += response;
				count[p]++;
				max[p] = Math.max(max[p], response);
				break;
			}
		}
		
		System.out.println("Suspensions:\t" + simulation.getInsertion().getSuspensions());
		System.out.println("Dummy jobs:\t" + simulation.getInsertion().getDummiesCreated());
		for(int p = 2; p <= 3; p++)
			System.out.println("Response time " + (p == 2 ? "medium" : "high") + ":\tcount " + count[p]
					+ "\tavg " + (count[p] == 0 ? 0.0 : Math.round(10.0 * sum[p] / count[p]) / 10.0) + "\tmax " + max[p]);
	}
}
