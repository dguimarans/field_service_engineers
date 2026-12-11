package run;

import problem.Instance;
import problem.Resource;
import simulation.*;
import solver.Insertion;
import solver.Solution;
import solver.SolutionChecker;
import java.util.ArrayList;

public class RunTest {
	
	public static void main(String[] args) {

		String instanceFile = args.length > 0 ? args[0] : "instances/scenario1.txt";

		Instance instance = new Instance(instanceFile);
		Insertion insertion = new Insertion(instance);
		
		long start = System.currentTimeMillis();
		Solution solution = insertion.solveByDistance();
		
//		solution.printSolution();
		
		Simulation simulation = new Simulation(instance, solution);
		simulation.run();
		long end = System.currentTimeMillis();
		
		solution.printSolution();
		System.out.println("CPU: " + (end - start)/1000.0);
		System.out.println("Deferred callbacks:\t" + simulation.getDeferredCallbacks());
		System.out.println("New routes (callbacks):\t" + simulation.getCallbackRoutesCreated());
		System.out.println("New routes (displaced):\t" + simulation.getDisplacedRoutesCreated());
		
		int[][] assignmentMatrix = solution.getResourceDayRoute();
		for(int i = 0; i < assignmentMatrix.length; i++) {
			for(int j = 0; j < assignmentMatrix[0].length; j++) {
				System.out.print(assignmentMatrix[i][j] + "\t");
			}
			System.out.print("\n");
		}
		
		int fses = 0;
		for(int i = 0; i < assignmentMatrix.length; i++) {
			for(int j = 0; j < assignmentMatrix[0].length; j++) {
				if(assignmentMatrix[i][j] >= 0) {
					fses++;
					break;
				}
			}
		}
		System.out.println("FSEs:\t" + fses);
		CallbackStats.print(instance, solution, simulation);
		
		SolutionChecker checker = new SolutionChecker(instance);
		ArrayList<String> violations = checker.check(solution);
		System.out.println("Overtime:\t" + solution.getOvertime() + " min in " + solution.getOvertimeRoutes() + " route-days");
		if(violations.isEmpty()) System.out.println("Feasibility: OK");
		else {
			System.out.println("Feasibility: " + violations.size() + " violations");
			for(int i = 0; i < Math.min(20, violations.size()); i++)
				System.out.println("  " + violations.get(i));
		}
		System.out.println("Warnings: " + checker.getWarnings().size());
		for(int i = 0; i < Math.min(20, checker.getWarnings().size()); i++)
			System.out.println("  " + checker.getWarnings().get(i));
	
		simulation.getMetrics().print();
	}

}
