package com.whatsapp.DAO;

import com.whatsapp.model.Participant;

import java.util.List;

public interface IParticipantDAO {
    void ajouter(Participant p, int groupeId);
    List<Participant> afficherParGroupe(int groupeId);
    void supprimer(int groupeId, int utilisateurId);
}
