package first.robot.mechanisms;

import module java.base;
import module wpilib;
import module wpilib.command3;

import com.revrobotics.spark.SparkLowLevel.MotorType;
import com.revrobotics.spark.SparkMax;

public class Roller implements Mechanism {
  private static final int LEADER_ID = 5;
  private static final int FOLLOWER_ID = 6;
  private static final double IN = 0.8;

  // planted: CAN-DUP with Arm.motor, and MOTOR-NO-CURRENT-LIMIT
  private final SparkMax leader = new SparkMax(CANPort.CAN_S0, LEADER_ID, MotorType.kBrushless);
  // Correct: the same ID as the leader, on another bus.
  private final SparkMax follower = new SparkMax(CANPort.CAN_S1, LEADER_ID, MotorType.kBrushless);
  private final SparkMax guide = new SparkMax(CANPort.CAN_S1, FOLLOWER_ID, MotorType.kBrushless);

  public Command collect() {
    return runRepeatedly(() -> {
          System.out.println("collecting"); // planted: LOOP-PRINT
          leader.set(IN); // planted: API-DEPRECATED, renamed setThrottle in 2027
        })
        .named("Roller Collect");
  }

  public Command eject() {
    return run(coroutine -> {
          while (true) {
            PIDController pid = new PIDController(IN, 0, 0); // planted: LOOP-ALLOC
            leader.setThrottle(pid.calculate(leader.getThrottle(), -IN));
            coroutine.yield();
          }
        })
        .named("Roller Eject");
  }
}
