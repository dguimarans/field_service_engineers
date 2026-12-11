package simulation;

import problem.Instance;
import problem.Task;

public class CallbackTime {

	// Time (day * 1440 + minutes since shift start) at which a callback is handled after the static deferral rule:
	// a callback that arrives after the shift ends, or that cannot finish within the shift of the day it occurs, is
	// deferred to the beginning of the next day. A callback with a partner callback is handled together with it, at the
	// earlier call time and with the longer of the two durations.
	// Callbacks that no FSE can serve on that day are deferred dynamically by the simulation (further days); that
	// cannot be predicted here.
	public static int effectiveCallTime(Instance instance, Task callback) {
		int timeEvent = callback.getTimeEvent();
		int duration = callback.getDuration();
		
		int id = callback.getTaskID();
		if(instance.isCollaboration(id) && instance.getCallbacks().containsKey(instance.getCollabPair(id))) {
			Task partner = instance.getCallback(instance.getCollabPair(id));
			timeEvent = Math.min(timeEvent, partner.getTimeEvent());
			duration = Math.max(duration, partner.getDuration());
		}
		
		int shift = instance.getShiftDuration();
		int day = timeEvent / 1440;
		int t = timeEvent % 1440;
		if(t >= shift || t + duration > shift) return (day + 1) * 1440;
		return timeEvent;
	}
	
	// Time at which the simulation handles a callback: its effective call time, except for high priority callbacks,
	// which are never deferred and are handled when they occur (a pair at the earlier call time)
	public static int handlingTime(Instance instance, Task callback) {
		if(!isHighPriority(instance, callback)) return effectiveCallTime(instance, callback);
		int timeEvent = callback.getTimeEvent();
		int id = callback.getTaskID();
		if(instance.isCollaboration(id) && instance.getCallbacks().containsKey(instance.getCollabPair(id)))
			timeEvent = Math.min(timeEvent, instance.getCallback(instance.getCollabPair(id)).getTimeEvent());
		return timeEvent;
	}
	
	// High priority callbacks (emergencies) are served on the day they occur, after the shift end if needed. A pair of
	// collaborative callbacks is high priority if either job is.
	public static boolean isHighPriority(Instance instance, Task callback) {
		if(callback.getPriority() == 3) return true;
		int id = callback.getTaskID();
		return instance.isCollaboration(id) && instance.getCallbacks().containsKey(instance.getCollabPair(id))
				&& instance.getCallback(instance.getCollabPair(id)).getPriority() == 3;
	}
}
