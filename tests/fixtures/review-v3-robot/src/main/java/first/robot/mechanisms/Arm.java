package first.robot.mechanisms;

import com.revrobotics.spark.SparkLowLevel.MotorType;
import com.revrobotics.spark.SparkMax;
import com.revrobotics.spark.config.SparkMaxConfig;
import org.wpilib.command3.Command;
import org.wpilib.command3.Coroutine;
import org.wpilib.command3.Mechanism;
import org.wpilib.hardware.bus.CANPort;
import org.wpilib.hardware.discrete.DigitalInput;

public class Arm implements Mechanism {
  private static final int MOTOR_ID = 5;
  private static final int LIMIT_PORT = 1;
  private static final int LIMIT_AMPS = 40;
  private static final double UP = 0.4;
  private static final double TOP = 12.0;

  private final SparkMax motor = new SparkMax(CANPort.CAN_S0, MOTOR_ID, MotorType.kBrushless);
  private final SparkMaxConfig config = new SparkMaxConfig();
  private final DigitalInput limitSwitch = new DigitalInput(LIMIT_PORT);

  public Arm() {
    config.smartCurrentLimit(LIMIT_AMPS);
  }

  /** Correct: the loop yields, and what comes before it runs once. */
  public Command raise() {
    return run(coroutine -> {
          System.out.println("raising");
          motor.configure(config, null, null);
          while (motor.getEncoder().getPosition() < TOP && !limitSwitch.get()) {
            motor.setThrottle(UP);
            coroutine.yield();
          }
          motor.setThrottle(0);
        })
        .whenCanceled(() -> motor.setThrottle(0))
        .named("Arm Raise");
  }

  /** Correct: a helper that takes the coroutine and pauses in its loop. */
  public Command raiseTwice() {
    return run(this::raiseBody).named("Arm Raise Twice");
  }

  private void raiseBody(Coroutine coroutine) {
    while (!limitSwitch.get()) {
      coroutine.waitUntil(limitSwitch::get);
    }
  }

  public Command stuck() {
    return run(coroutine -> {
          while (!limitSwitch.get()) { // planted: LOOP-BLOCK, never yields
            motor.setThrottle(UP);
          }
        })
        .named("Arm Stuck");
  }

  /** Not called by the Commands v3 scheduler, so nothing here runs every loop. */
  public void periodic() {
    System.out.println("never called");
    motor.setThrottle(UP);
  }
}
