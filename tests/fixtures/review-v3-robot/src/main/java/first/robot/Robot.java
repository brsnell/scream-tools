package first.robot;

import first.robot.mechanisms.Arm;
import first.robot.mechanisms.Roller;
import org.wpilib.command3.Scheduler;
import org.wpilib.command3.button.CommandGamepad;
import org.wpilib.framework.TimedRobot;
import org.wpilib.system.Timer;

public class Robot extends TimedRobot {
  private static final int DRIVER_PORT = 0;

  private final Arm arm = new Arm();
  private final Roller roller = new Roller();
  private final CommandGamepad driver = new CommandGamepad(DRIVER_PORT);

  public Robot() {
    driver.faceDown().onTrue(arm.raise());
    driver.faceUp().whileTrue(arm.stuck());
    driver.faceLeft().onTrue(roller.eject());
    driver.faceRight().whileTrue(roller.collect());
  }

  @Override
  public void robotPeriodic() {
    Scheduler.getDefault().run();
  }

  public void autonomousInit() {} // planted: API-DEPRECATED, renamed autonomousStart in 2027

  @Override
  public void teleopStart() {
    Timer.delay(0.5); // planted: LOOP-BLOCK in a 2027 method name
  }

  @Override
  public void utilityPeriodic() {
    System.out.println("utility"); // planted: LOOP-PRINT in a 2027 method name
  }
}
