package frc.robot.commands;

import edu.wpi.first.wpilibj2.command.Command;
import frc.robot.Constants.IntakeConstants;
import frc.robot.subsystems.Intake;

public class WaitForPiece extends Command {
  private final Intake intake;

  public WaitForPiece(Intake intake) {
    this.intake = intake;
    addRequirements(intake);
  }

  @Override
  public void execute() {
    intake.setSpeed(IntakeConstants.COLLECT_SPEED);
  }

  @Override
  public boolean isFinished() {
    return intake.hasPiece(); // clean: LOOP-BLOCK (checks once per loop instead of waiting)
  }

  @Override
  public void end(boolean interrupted) {
    intake.setSpeed(0); // clean: CMD-NO-STOP
  }
}
