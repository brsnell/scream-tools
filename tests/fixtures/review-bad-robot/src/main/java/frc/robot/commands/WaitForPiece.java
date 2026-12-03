package frc.robot.commands;

import edu.wpi.first.wpilibj2.command.Command;
import frc.robot.subsystems.Intake;

public class WaitForPiece extends Command {
  private final Intake intake;

  public WaitForPiece(Intake intake) {
    this.intake = intake;
    addRequirements(intake);
  }

  @Override
  public void execute() {
    intake.waitForPiece();
  }
}
